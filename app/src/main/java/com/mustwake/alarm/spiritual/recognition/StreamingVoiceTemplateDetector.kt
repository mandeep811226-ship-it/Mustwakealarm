package com.mustwake.alarm.spiritual.recognition

/** Result of evaluating a live phrase window. Frame positions are global when available. */
data class VoiceUtteranceEvaluation(
    val accepted: Boolean,
    val positiveScore: Double,
    val negativeScore: Double,
    val featureFrames: Int,
    val reason: String,
    val templateIndex: Int,
    val matchStartFrame: Long = -1L,
    val matchEndFrameExclusive: Long = -1L,
    val templateCoverage: Double = 0.0,
    val supportingTemplates: Int = 0
)

/**
 * Full-template phrase detection with diagnostic-only partial matching and an
 * explicit non-target speech veto. Speaker identity checks are intentionally disabled.
 */
class StreamingVoiceTemplateDetector(
    profile: VoiceTemplateStore.Profile,
    private val minimumMatchGapMillis: Long = 300L,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val fullMatcher = SubsequenceDtwMatcher(
        profile.templates,
        profile.threshold,
        minimumTemplateCoverage = 1.0
    )
    private val partialMatcher = SubsequenceDtwMatcher(
        profile.templates,
        profile.threshold,
        minimumTemplateCoverage = SubsequenceDtwMatcher.DEFAULT_MIN_TEMPLATE_COVERAGE
    )
    // These are explicit non-target utterances (for example "Hello"), not
    // speaker-identity negatives. A matching negative phrase vetoes a count.
    private val negativeMatcher = profile.negativeTemplates.takeIf { it.isNotEmpty() }?.let {
        SubsequenceDtwMatcher(
            it,
            profile.negativeThreshold,
            minimumTemplateCoverage = 1.0
        )
    }
    val referenceTemplateFrames = profile.templates.map { it.size }.sorted()[profile.templates.size / 2]
    val minimumFramesForFullEvaluation = kotlin.math.ceil(
        referenceTemplateFrames.toDouble() / SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO
    ).toInt().coerceAtLeast(8)
    private val minimumUtteranceFrames = kotlin.math.ceil(
        referenceTemplateFrames * SubsequenceDtwMatcher.DEFAULT_MIN_TEMPLATE_COVERAGE /
            SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO
    ).toInt().coerceAtLeast(8)

    private var lastAcceptedStartFrame = -1L
    private var lastAcceptedEndFrame = -1L
    private var lastMatchAtMillis: Long? = null
    private var anonymousFrameCursor = 0L

    data class Detection(
        val score: Double,
        val negativeScore: Double,
        val templateIndex: Int,
        val frameIndex: Long,
        val startFrame: Long = -1L,
        val endFrameExclusive: Long = -1L,
        val templateCoverage: Double = 1.0,
        val supportingTemplates: Int = 0
    )

    val minimumFramesForPartialEvaluation: Int
        get() = minimumUtteranceFrames

    val maximumTemplateFrames: Int = referenceTemplateFrames

    fun evaluateFullStream(
        features: List<FloatArray>,
        globalFrameOffset: Long
    ): VoiceUtteranceEvaluation = evaluate(features, globalFrameOffset, partial = false)

    fun evaluatePartialUtterance(
        features: List<FloatArray>,
        globalFrameOffset: Long
    ): VoiceUtteranceEvaluation = evaluate(features, globalFrameOffset, partial = true)

    /** Only a complete target phrase can produce an accepted detection. */
    fun evaluateUtterance(features: List<FloatArray>): VoiceUtteranceEvaluation {
        val result = evaluateFullStream(features, anonymousFrameCursor)
        anonymousFrameCursor += features.size
        return result
    }

    fun detectUtterance(features: List<FloatArray>): Detection? {
        val evaluation = evaluateUtterance(features)
        if (!evaluation.accepted) return null
        return Detection(
            score = evaluation.positiveScore,
            negativeScore = evaluation.negativeScore,
            templateIndex = evaluation.templateIndex,
            frameIndex = evaluation.matchEndFrameExclusive,
            startFrame = evaluation.matchStartFrame,
            endFrameExclusive = evaluation.matchEndFrameExclusive,
            templateCoverage = evaluation.templateCoverage,
            supportingTemplates = evaluation.supportingTemplates
        )
    }

    private fun evaluate(
        features: List<FloatArray>,
        globalFrameOffset: Long,
        partial: Boolean
    ): VoiceUtteranceEvaluation {
        require(features.all { it.size == 13 && it.all(Float::isFinite) }) {
            "Utterance contains invalid MFCC feature frames."
        }
        val minRequired = if (partial) minimumUtteranceFrames
            else kotlin.math.ceil(maximumTemplateFrames.toDouble() / SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO).toInt()
        if (features.size < minRequired) {
            return VoiceUtteranceEvaluation(
                false, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                features.size, "TOO_SHORT", -1
            )
        }

        val match = if (partial) partialMatcher.score(features) else fullMatcher.score(features)
        val negativeMatch = if (partial) null else negativeMatcher?.score(features)
        val negativeScore = negativeMatch?.score ?: Double.POSITIVE_INFINITY

        val matchForRange = if (match.accepted) match else negativeMatch ?: match
        val matchStart = if (matchForRange.streamStartFrame >= 0) {
            globalFrameOffset + matchForRange.streamStartFrame
        } else -1L
        val matchEnd = if (matchForRange.streamEndFrameExclusive >= 0) {
            globalFrameOffset + matchForRange.streamEndFrameExclusive
        } else -1L

        // A non-target phrase such as "Hello" can resemble a target template.
        // Explicitly enrolled negative speech is checked first and vetoes it.
        if (negativeMatch?.accepted == true) {
            return VoiceUtteranceEvaluation(
                false, match.score, negativeScore, features.size,
                "NEGATIVE_PHRASE_MATCHED", match.templateIndex,
                matchStart, matchEnd, negativeMatch.templateCoverage,
                negativeMatch.supportingTemplates
            )
        }
        if (!match.accepted) {
            return VoiceUtteranceEvaluation(
                false, match.score, negativeScore, features.size,
                if (partial) "NO_PARTIAL_MATCH" else "NO_FULL_MATCH",
                match.templateIndex,
                matchStart, matchEnd, match.templateCoverage,
                match.supportingTemplates
            )
        }

        // Partial alignment remains visible to diagnostics, but it must never
        // increment Jaap progress. The live stream may contain ordinary speech
        // or only the first/last half of the target phrase.
        if (partial) {
            return VoiceUtteranceEvaluation(
                false, match.score, negativeScore, features.size,
                "PARTIAL_NOT_COUNTABLE", match.templateIndex,
                matchStart, matchEnd, match.templateCoverage, match.supportingTemplates
            )
        }
        // The same phrase may still be present in an overlapping scan window.
        // Reject overlap, but permit the immediately following phrase in a continuous stream.
        if (lastAcceptedEndFrame >= 0L && matchStart < lastAcceptedEndFrame - 2L) {
            return VoiceUtteranceEvaluation(
                false, match.score, negativeScore, features.size,
                "OVERLAPPING_DUPLICATE", match.templateIndex,
                matchStart, matchEnd, match.templateCoverage, match.supportingTemplates
            )
        }

        val now = clockMillis()
        val lastTime = lastMatchAtMillis
        if (lastTime != null && now - lastTime < minimumMatchGapMillis &&
            lastAcceptedEndFrame >= 0L && matchStart <= lastAcceptedEndFrame + 2L
        ) {
            return VoiceUtteranceEvaluation(
                false, match.score, negativeScore, features.size,
                "DEBOUNCED", match.templateIndex,
                matchStart, matchEnd, match.templateCoverage, match.supportingTemplates
            )
        }

        lastAcceptedStartFrame = matchStart
        lastAcceptedEndFrame = matchEnd
        lastMatchAtMillis = now
        return VoiceUtteranceEvaluation(
            true, match.score, negativeScore, features.size,
            "MATCHED",
            match.templateIndex,
            matchStart,
            matchEnd,
            match.templateCoverage,
            match.supportingTemplates
        )
    }

    fun reset() {
        lastAcceptedStartFrame = -1L
        lastAcceptedEndFrame = -1L
        lastMatchAtMillis = null
        anonymousFrameCursor = 0L
    }
}
