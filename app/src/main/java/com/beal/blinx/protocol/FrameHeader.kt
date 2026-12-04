package com.beal.blinx.protocol

import java.nio.ByteBuffer

/** The fixed 12-byte header carried by every frame. See docs/PROTOCOL.md. */
data class FrameHeader(
    val cipher: Cipher,
    /** Key check value, 0..0xFFFF. */
    val kcv: Int,
    /** Random message id; all 32 bits are significant (treat as unsigned). */
    val msgId: Int,
    val index: Int,
    val total: Int,
) {
    init {
        require(kcv in 0..0xFFFF) { "kcv out of range: $kcv" }
        require(total in 1..MAX_FRAMES) { "total out of range: $total" }
        require(index in 0 until total) { "index $index out of range for total $total" }
    }

    fun encode(): ByteArray = ByteBuffer.allocate(SIZE)
        .put(MAGIC)
        .put(((VERSION shl 4) or cipher.id).toByte())
        .putShort(kcv.toShort())
        .putInt(msgId)
        .putShort(index.toShort())
        .putShort(total.toShort())
        .array()

    /** Authenticated data: this header with the index zeroed, identical for every frame of a message. */
    fun aad(): ByteArray = copy(index = 0).encode()

    companion object {
        const val SIZE = 12
        const val VERSION = 1
        const val MAX_FRAMES = 0xFFFF

        /** Never the first byte of valid UTF-8, so text QR codes are cleanly "not BLInX". */
        const val MAGIC: Byte = 0xB1.toByte()

        fun decode(frame: ByteArray): FrameHeader {
            if (frame.size <= SIZE || frame[0] != MAGIC) fail(ProtocolException.NOT_BLINX, "not a BLInX frame")
            val buf = ByteBuffer.wrap(frame, 1, SIZE - 1)
            val versionCipher = buf.get().toInt() and 0xFF
            val version = versionCipher ushr 4
            if (version != VERSION) fail(ProtocolException.UNSUPPORTED_VERSION, "unsupported version $version")
            val cipherId = versionCipher and 0x0F
            val cipher = Cipher.fromId(cipherId)
                ?: fail(ProtocolException.UNSUPPORTED_CIPHER, "unsupported cipher $cipherId")
            val kcv = buf.getShort().toInt() and 0xFFFF
            val msgId = buf.getInt()
            val index = buf.getShort().toInt() and 0xFFFF
            val total = buf.getShort().toInt() and 0xFFFF
            if (total == 0 || index >= total) fail(ProtocolException.MALFORMED, "index $index / total $total")
            return FrameHeader(cipher, kcv, msgId, index, total)
        }
    }
}
