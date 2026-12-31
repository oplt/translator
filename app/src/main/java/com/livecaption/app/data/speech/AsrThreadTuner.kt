package com.livecaption.app.data.speech

import com.livecaption.app.core.AppConfig

/**
 * Selects Sherpa/ONNX intra-op thread count without blindly scaling to CPU core count,
 * which can hurt mobile latency due to big.LITTLE core migration and memory contention.
 */
object AsrThreadTuner {
    fun selectNumThreads(
        isLowRam: Boolean,
        availableProcessors: Int,
        override: Int = 0
    ): Int {
        if (override in 1..AppConfig.MAX_ASR_THREADS) {
            return override
        }
        return if (isLowRam || availableProcessors <= 2) {
            1
        } else {
            AppConfig.ASR_NUM_THREADS
        }
    }
}
