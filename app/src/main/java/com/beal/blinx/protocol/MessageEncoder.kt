package com.beal.blinx.protocol

import java.security.SecureRandom

/** Turns an [Envelope] into the ordered list of frames to display as QR codes. */
object MessageEncoder {
    private val random = SecureRandom()

    fun newMsgId(): Int = random.nextInt()

    fun encode(
        envelope: Envelope,
        chunkSize: Int,
        msgId: Int = newMsgId(),
        cipher: Cipher = Cipher.NONE,
        kcv: Int = 0,
    ): List<ByteArray> {
        require(chunkSize > 0) { "chunkSize must be positive" }
        val plaintext = envelope.encode()
        val total = (plaintext.size + Cipher.TAG_SIZE + chunkSize - 1) / chunkSize
        require(total <= FrameHeader.MAX_FRAMES) { "message needs $total frames; max is ${FrameHeader.MAX_FRAMES}" }

        val first = FrameHeader(cipher, kcv, msgId, index = 0, total = total)
        val sealed = cipher.seal(first.aad(), plaintext)
        check(sealed.size == plaintext.size + Cipher.TAG_SIZE)

        return List(total) { index ->
            val from = index * chunkSize
            first.copy(index = index).encode() + sealed.copyOfRange(from, minOf(from + chunkSize, sealed.size))
        }
    }
}
