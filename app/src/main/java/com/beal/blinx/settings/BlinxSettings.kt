package com.beal.blinx.settings

import com.beal.blinx.protocol.FrameHeader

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
    /** Block screenshots and screen recording of the QR player (FLAG_SECURE). */
    val secureDisplay: Boolean = true,
) {
    /** Clamp values that depend on each other (chunk size must fit the chosen ECC level). */
    fun normalized(): BlinxSettings = copy(
        chunkSizeBytes = chunkSizeBytes.coerceIn(MIN_CHUNK_BYTES, maxChunkBytes(errorCorrection)),
        framesPerSecond = framesPerSecond.coerceIn(FPS_RANGE),
    )

    companion object {
        const val CHUNK_STEP_BYTES = 32
        const val MIN_CHUNK_BYTES = 64
        val FPS_RANGE = 1..15
        val MAX_FILE_SIZE_OPTIONS = listOf(256L * 1024, 1L * 1024 * 1024, 4L * 1024 * 1024, 16L * 1024 * 1024)

        /** Largest chunk (rounded down to [CHUNK_STEP_BYTES]) that fits in a v40 QR code at [ecc]. */
        fun maxChunkBytes(ecc: QrErrorCorrection): Int =
            (ecc.maxQrBytes - FrameHeader.SIZE) / CHUNK_STEP_BYTES * CHUNK_STEP_BYTES
    }
}
