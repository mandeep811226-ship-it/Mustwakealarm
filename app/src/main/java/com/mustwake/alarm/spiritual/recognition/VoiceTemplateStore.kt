package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/** Device-local derived MFCC data only. Raw microphone PCM is never stored. */
class VoiceTemplateStore(context: Context) {
    private val root = File(context.noBackupFilesDir, "voice_templates").apply { mkdirs() }

    data class Profile(
        val practiceId: String,
        val threshold: Double,
        val templates: List<List<FloatArray>>,
        val negativeThreshold: Double,
        val negativeTemplates: List<List<FloatArray>>
    )

    fun save(profile: Profile) {
        require(profile.practiceId.isNotBlank()) { "Practice ID is blank. Select a saved spiritual practice and retry." }
        require(profile.threshold > 0.0 && profile.threshold.isFinite()) { "Calculated positive voice threshold is invalid: " + profile.threshold }
        require(profile.negativeThreshold > profile.threshold && profile.negativeThreshold.isFinite()) { "Calculated optional negative threshold is invalid." }
        require(profile.templates.size in 6..20) { "Enrollment requires 6–20 positive samples." }
        require(profile.negativeTemplates.size in 0..20) { "Enrollment allows 0–20 optional negative samples." }
        require((profile.templates + profile.negativeTemplates).all { it.size in 5..1_000 }) { "A saved recording has too few or too many MFCC frames. Re-record the sample." }
        val target = fileFor(profile.practiceId)
        val temp = File(root, target.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(profile.practiceId)
            out.writeDouble(profile.threshold)
            out.writeDouble(profile.negativeThreshold)
            writeTemplates(out, profile.templates)
            writeTemplates(out, profile.negativeTemplates)
            out.flush()
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            check(temp.delete()) { "Could not finalize voice profile." }
        }
    }

    fun load(practiceId: String): Profile? {
        val file = fileFor(practiceId)
        if (!file.isFile || file.length() !in 32L..MAX_FILE_BYTES) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                require(input.readInt() == MAGIC)
                val version = input.readInt()
                require(version in 2..VERSION) { "Voice profile needs re-enrollment." }
                require(input.readUTF() == practiceId)
                val threshold = input.readDouble()
                val negativeThreshold = input.readDouble()
                require(threshold > 0.0 && threshold.isFinite())
                require(negativeThreshold > threshold && negativeThreshold.isFinite())
                val positive = readTemplates(input)
                val negative = readTemplates(input, allowEmpty = version >= 3)
                require(positive.size in 6..20 && negative.size in (if (version >= 3) 0..20 else 6..20))
                require(input.available() == 0)
                Profile(practiceId, threshold, positive, negativeThreshold, negative)
            }
        }.getOrNull()
    }

    private fun writeTemplates(out: DataOutputStream, templates: List<List<FloatArray>>) {
        out.writeInt(templates.size)
        templates.forEach { template ->
            out.writeInt(template.size)
            template.forEach { frame ->
                require(frame.size == 13 && frame.all(Float::isFinite)) { "A voice feature frame is corrupt or has an unexpected dimension. Profile was not saved." }
                frame.forEach(out::writeFloat)
            }
        }
    }

    private fun readTemplates(input: DataInputStream, allowEmpty: Boolean = false): List<List<FloatArray>> {
        val count = input.readInt()
        require(count in (if (allowEmpty) 0..20 else 6..20)) { "Voice profile contains an invalid sample count: " + count }
        return List(count) {
            val frames = input.readInt()
            require(frames in 5..1_000) { "Voice profile sample has an invalid frame count: " + frames }
            List(frames) { FloatArray(13) { input.readFloat().also { v -> require(v.isFinite()) } } }
        }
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
        private const val VERSION = 3
        private const val MAX_FILE_BYTES = 4L * 1024L * 1024L
    }
}
