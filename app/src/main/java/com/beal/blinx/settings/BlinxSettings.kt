package com.beal.blinx.settings

/**
 * QR error-correction level, with the byte-mode capacity of the largest QR code
 * (version 40) at that level.
 */
enum class QrErrorCorrection(val maxQrBytes: Int) {
    L(2953),
    M(2331),
    Q(1663),
    H(1273),
}

data class BlinxSettings(
    val errorCorrection: QrErrorCorrection = QrErrorCorrection.M,
    val chunkSizeBytes: Int = 512,
    val framesPerSecond: Int = 5,
    val maxFileSizeBytes: Long = 1L * 1024 * 1024,
) {
    /** Clamp values that depend on each other (chunk size must fit the chosen ECC level). */
    fun normalized(): BlinxSettings = copy(
        chunkSizeBytes = chunkSizeBytes.coerceIn(MIN_CHUNK_BYTES, maxChunkBytes(errorCorrection)),
        framesPerSecond = framesPerSecond.coerceIn(FPS_RANGE),
    )

    companion object {
        /** Size of the per-frame BLInX header; finalized with the protocol in phase 1. */
        const val FRAME_HEADER_BYTES = 20
        const val CHUNK_STEP_BYTES = 32
        const val MIN_CHUNK_BYTES = 64
        val FPS_RANGE = 1..15
        val MAX_FILE_SIZE_OPTIONS = listOf(256L * 1024, 1L * 1024 * 1024, 4L * 1024 * 1024, 16L * 1024 * 1024)

        /** Largest chunk (rounded down to [CHUNK_STEP_BYTES]) that fits in a v40 QR code at [ecc]. */
        fun maxChunkBytes(ecc: QrErrorCorrection): Int =
            (ecc.maxQrBytes - FRAME_HEADER_BYTES) / CHUNK_STEP_BYTES * CHUNK_STEP_BYTES
    }
}
