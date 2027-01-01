package com.livecaption.app.service

object ProcessingDelayState {
    const val SOURCE_CAPTION_DELAY_MS = 2_000
    const val TRANSLATION_DELAY_MS = 3_000
    const val QUEUE_DELAY_THRESHOLD_MS = 2_000
    const val RECOGNITION_DELAY_THRESHOLD_MS = 2_000

    fun isDelayed(queueAgeMs: Long, recognitionMs: Long): Boolean =
        queueAgeMs >= QUEUE_DELAY_THRESHOLD_MS ||
            recognitionMs >= RECOGNITION_DELAY_THRESHOLD_MS

    fun status(queueAgeMs: Long, recognitionMs: Long): String? =
        if (isDelayed(queueAgeMs, recognitionMs)) "Processing delayed" else null
}
