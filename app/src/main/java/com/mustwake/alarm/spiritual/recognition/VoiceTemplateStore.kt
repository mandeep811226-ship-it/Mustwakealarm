package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/** Device-local derived MFCC data only. Raw microphone PCM is never stored. */
class VoiceTemplateStore(context: Context) {
    private val root = File(context.noBackupFilesDir, "voice_templates").apply { mkdirs() }

    data class LoadResult(val profile: Profile?, val failureReason: String?)

    data class Profile(
        val practiceId: String,
        val threshold: Double,
        val templates: List<List<FloatArray>>,
        val negativeThreshold: Double,
        // Non-target speech examples (e.g. "Hello"), not speaker-identity samples.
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

    fun load(practiceId: String): Profile? = loadDetailed(practiceId).profile

    fun loadDetailed(practiceId: String): LoadResult {
        if (practiceId.isBlank()) return LoadResult(null, "Practice ID is blank.")
        val file = fileFor(practiceId)
        if (!file.isFile) return LoadResult(null, "No profile file exists for this Practice ID.")
        if (file.length() !in 32L..MAX_FILE_BYTES) {
            return LoadResult(null, "Profile file size is invalid (" + file.length() + " bytes). Re-enroll this practice.")
        }
        return try {
            val profile = DataInputStream(file.inputStream().buffered()).use { input ->
                require(input.readInt() == MAGIC) { "Profile signature is invalid. Re-enroll this practice." }
                val version = input.readInt()
                require(version == VERSION) {
                    "This voice profile was created with an older microphone-processing/MFCC pipeline (format " + version +
                        "). The audio-feature engine has been corrected; record at least 6 fresh samples to rebuild this practice profile."
                }
                require(input.readUTF() == practiceId) { "Profile belongs to a different Practice ID." }
                val threshold = input.readDouble()
                val negativeThreshold = input.readDouble()
                require(threshold > 0.0 && threshold.isFinite()) { "Saved positive threshold is invalid." }
                require(negativeThreshold > threshold && negativeThreshold.isFinite()) { "Saved optional negative threshold is invalid." }
                val positive = readTemplates(input)
                val negative = readTemplates(input, allowEmpty = version >= 3)
                require(positive.size in 6..20 && negative.size in (if (version >= 3) 0..20 else 6..20)) {
                    "Saved profile sample counts are invalid. Positive=" + positive.size + "; optional negative=" + negative.size + "."
                }
                require(input.available() == 0) { "Profile contains unexpected trailing data." }
                Profile(practiceId, threshold, positive, negativeThreshold, negative)
            }
            LoadResult(profile, null)
        } catch (failure: Throwable) {
            LoadResult(null, failure.message ?: failure.javaClass.simpleName)
        }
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
            List(frames) { FloatArray(13) { input.readFloat().also { v -> require(v.isFinite()) { "Saved profile contains a non-finite audio feature." } } } }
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
        private const val VERSION = 7
        private const val MAX_FILE_BYTES = 4L * 1024L * 1024L
    }
}
