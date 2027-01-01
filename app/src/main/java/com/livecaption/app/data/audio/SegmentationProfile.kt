package com.livecaption.app.data.audio

import com.livecaption.app.core.AppConfig
import com.livecaption.app.domain.model.Language

/** Session configuration shared by live capture and corpus replay. */
data class SegmentationProfile(
    val threshold: Float = AppConfig.VAD_THRESHOLD,
    val minSpeechMs: Int = AppConfig.VAD_MIN_SPEECH_DURATION_MS,
    val minSilenceMs: Int = AppConfig.VAD_MIN_SILENCE_DURATION_MS,
    val preRollMs: Int = AppConfig.VAD_PRE_ROLL_MS,
    val retainShortContinuation: Boolean = false,
    val forcedCutOverlapMs: Int = 0,
    val maxSegmentMs: Int = AppConfig.MAX_SEGMENT_DURATION_MS,
    val usePartialPunctuation: Boolean = true
) {
    init {
        require(threshold > 0f && threshold <= 1f)
        require(minSpeechMs in 1..1_000 && minSilenceMs in 1..2_000)
        require(preRollMs in 0..1_000)
        require(maxSegmentMs in 3_000..AppConfig.MAX_SEGMENT_DURATION_MS)
        require(forcedCutOverlapMs in 0..2_000)
    }

    internal val minSpeechSamples get() = samples(minSpeechMs)
    internal val minSilenceSamples get() = samples(minSilenceMs)
    internal val sentenceSilenceSamples get() = samples(minOf(minSilenceMs, 256))
    internal val preRollSamples get() = samples(preRollMs)
    internal val maxSegmentSamples get() = samples(maxSegmentMs)
    internal val forcedCutOverlapSamples get() = samples(forcedCutOverlapMs)

    private fun samples(ms: Int) = AppConfig.SAMPLE_RATE_HZ * ms / 1_000

    companion object {
        /**
         * Returns a tuned segmentation profile for the selected source language and acoustic
         * environment, enabling forced-cut overlap so boundary words are preserved at forced cuts.
         */
        fun forCondition(
            language: Language,
            noisyEnvironment: Boolean = false
        ): SegmentationProfile {
            // Languages with shorter frequent function words benefit from slightly lower silence
            // wait in quiet conditions, while noisy environments raise threshold and minSpeechMs
            // to reject background babble/pink noise.
            val baseSilenceMs = when (language.bcp47Tag) {
                "nl" -> 640
                "tr", "de" -> 300
                else -> AppConfig.VAD_MIN_SILENCE_DURATION_MS
            }
            return if (noisyEnvironment) {
                SegmentationProfile(
                    threshold = 0.6f,
                    minSpeechMs = 300,
                    minSilenceMs = if (language == Language.DUTCH) 640 else 450,
                    preRollMs = 250,
                    retainShortContinuation = true,
                    forcedCutOverlapMs = AppConfig.VAD_FORCED_CUT_OVERLAP_MS,
                    maxSegmentMs = AppConfig.LIVE_SEGMENT_DURATION_MS,
                    usePartialPunctuation = language != Language.DUTCH
                )
            } else {
                SegmentationProfile(
                    threshold = AppConfig.VAD_THRESHOLD,
                    minSpeechMs = AppConfig.VAD_MIN_SPEECH_DURATION_MS,
                    minSilenceMs = baseSilenceMs,
                    preRollMs = AppConfig.VAD_PRE_ROLL_MS,
                    retainShortContinuation = true,
                    forcedCutOverlapMs = AppConfig.VAD_FORCED_CUT_OVERLAP_MS,
                    maxSegmentMs = AppConfig.LIVE_SEGMENT_DURATION_MS,
                    usePartialPunctuation = language != Language.DUTCH
                )
            }
        }
    }
}
