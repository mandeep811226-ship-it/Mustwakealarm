package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * App-private storage for derived MFCC templates only. Raw PCM is never accepted
 * by this API. Files live under noBackupFilesDir and are therefore excluded from
 * Android Auto Backup. A phrase change must explicitly delete and re-enroll.
 */
class VoiceTemplateStore(context: Context) {
    private val root = File(context.noBackupFilesDir, "voice_templates").apply { mkdirs() }

    data class Profile(
        val practiceId: String,
        val threshold: Double,
        val templates: List<List<FloatArray>>
    )

    fun save(profile: Profile) {
        require(profile.practiceId.isNotBlank())
        require(profile.threshold > 0.0 && profile.threshold.isFinite())
        require(profile.templates.size in 6..20) { "Enrollment requires 6–20 valid samples." }
        require(profile.templates.all { it.size in 5..1_000 })
        val target = fileFor(profile.practiceId)
        val temp = File(root, target.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(profile.practiceId)
            out.writeDouble(profile.threshold)
            out.writeInt(profile.templates.size)
            profile.templates.forEach { template ->
                out.writeInt(template.size)
                template.forEach { frame ->
                    require(frame.size == 13 && frame.all(Float::isFinite))
                    frame.forEach(out::writeFloat)
                }
            }
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    fun load(practiceId: String): Profile? {
        val file = fileFor(practiceId)
        if (!file.isFile || file.length() !in 32L..MAX_FILE_BYTES) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                require(input.readInt() == MAGIC)
                require(input.readInt() == VERSION)
                require(input.readUTF() == practiceId)
                val threshold = input.readDouble()
                require(threshold > 0.0 && threshold.isFinite())
                val count = input.readInt()
                require(count in 6..20)
                val templates = List(count) {
                    val frames = input.readInt()
                    require(frames in 5..1_000)
                    List(frames) { FloatArray(13) { input.readFloat().also { v -> require(v.isFinite()) } } }
                }
                require(input.available() == 0)
                Profile(practiceId, threshold, templates)
            }
        }.getOrNull()
    }

    fun delete(practiceId: String): Boolean = fileFor(practiceId).delete()
    fun isTrained(practiceId: String): Boolean = load(practiceId) != null

    private fun fileFor(id: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(root, "$digest.mfcc")
    }

    companion object {
        private const val MAGIC = 0x4D574D46
        private const val VERSION = 1
        private const val MAX_FILE_BYTES = 2L * 1024L * 1024L
    }
}
