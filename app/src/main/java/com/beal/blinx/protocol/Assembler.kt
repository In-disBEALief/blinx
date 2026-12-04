package com.beal.blinx.protocol

/**
 * Collects frames for a single message. Latches onto the msgId of the first valid frame
 * and ignores frames from other messages. Not thread-safe; feed it from one thread.
 */
class Assembler {
    sealed interface Result {
        /** Not a BLInX frame at all (some other QR code). */
        data object NotBlinx : Result
        /** A BLInX frame we cannot handle; worth telling the user. [code] is a [ProtocolException] code. */
        data class Rejected(val code: String, val message: String) : Result
        /** Valid frame belonging to a different message than the one we latched onto. */
        data object OtherMessage : Result
        data class Duplicate(val received: Int, val total: Int) : Result
        data class Accepted(val index: Int, val received: Int, val total: Int) : Result
        /** All chunks received and the message opened successfully. */
        data class Complete(val envelope: Envelope) : Result
    }

    private var header: FrameHeader? = null
    private var chunks: Array<ByteArray?> = emptyArray()
    private var completed: Envelope? = null

    var received: Int = 0
        private set

    val total: Int get() = chunks.size
    val msgId: Int? get() = header?.msgId

    fun isReceived(index: Int): Boolean = chunks.getOrNull(index) != null

    fun reset() {
        header = null
        chunks = emptyArray()
        received = 0
        completed = null
    }

    fun accept(frame: ByteArray): Result {
        val incoming = try {
            FrameHeader.decode(frame)
        } catch (e: ProtocolException) {
            return if (e.code == ProtocolException.NOT_BLINX) Result.NotBlinx else Result.Rejected(e.code, e.message.orEmpty())
        }

        val latched = header
        if (latched == null) {
            header = incoming
            chunks = arrayOfNulls(incoming.total)
        } else {
            if (incoming.msgId != latched.msgId) return Result.OtherMessage
            if (incoming.cipher != latched.cipher || incoming.kcv != latched.kcv || incoming.total != latched.total) {
                return Result.Rejected(ProtocolException.MALFORMED, "frame header inconsistent with message")
            }
        }

        completed?.let { return Result.Duplicate(received, total) }
        if (chunks[incoming.index] != null) return Result.Duplicate(received, total)

        chunks[incoming.index] = frame.copyOfRange(FrameHeader.SIZE, frame.size)
        received++
        if (received < total) return Result.Accepted(incoming.index, received, total)

        return try {
            val sealed = chunks.fold(ByteArray(0)) { acc, c -> acc + c!! }
            val envelope = Envelope.decode(incoming.cipher.open(incoming.aad(), sealed))
            completed = envelope
            Result.Complete(envelope)
        } catch (e: ProtocolException) {
            Result.Rejected(e.code, e.message.orEmpty())
        }
    }
}
