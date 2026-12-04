package com.beal.blinx.protocol

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/** The plaintext payload of a message: what was sent plus enough metadata to present or save it. */
class Envelope(
    val kind: Kind,
    val name: String,
    val mimeType: String,
    val content: ByteArray,
) {
    enum class Kind(val code: Int) { TEXT(0x01), FILE(0x02) }

    fun encode(): ByteArray {
        val nameBytes = name.encodeToByteArray()
        val mimeBytes = mimeType.encodeToByteArray()
        require(nameBytes.size <= MAX_STRING_BYTES) { "name too long" }
        require(mimeBytes.size <= MAX_STRING_BYTES) { "mime type too long" }
        return ByteBuffer.allocate(3 + nameBytes.size + mimeBytes.size + content.size)
            .put(kind.code.toByte())
            .put(nameBytes.size.toByte()).put(nameBytes)
            .put(mimeBytes.size.toByte()).put(mimeBytes)
            .put(content)
            .array()
    }

    override fun equals(other: Any?): Boolean = other is Envelope &&
        kind == other.kind && name == other.name && mimeType == other.mimeType && content.contentEquals(other.content)

    override fun hashCode(): Int = ((kind.hashCode() * 31 + name.hashCode()) * 31 + mimeType.hashCode()) * 31 +
        content.contentHashCode()

    override fun toString(): String = "Envelope($kind, name=$name, mime=$mimeType, ${content.size} bytes)"

    companion object {
        const val MAX_STRING_BYTES = 255
        const val TEXT_MIME = "text/plain; charset=utf-8"

        fun text(text: String) = Envelope(Kind.TEXT, "", TEXT_MIME, text.encodeToByteArray())

        fun decode(bytes: ByteArray): Envelope = try {
            val buf = ByteBuffer.wrap(bytes)
            val kindCode = buf.get().toInt() and 0xFF
            val kind = Kind.entries.find { it.code == kindCode }
                ?: fail(ProtocolException.MALFORMED, "unknown envelope kind $kindCode")
            val name = buf.readString()
            val mime = buf.readString()
            Envelope(kind, name, mime, ByteArray(buf.remaining()).also { buf.get(it) })
        } catch (e: BufferUnderflowException) {
            fail(ProtocolException.MALFORMED, "envelope truncated")
        } catch (e: CharacterCodingException) {
            fail(ProtocolException.MALFORMED, "invalid UTF-8")
        }

        private fun ByteBuffer.readString(): String {
            val len = get().toInt() and 0xFF
            return ByteArray(len).also { get(it) }.decodeToString(throwOnInvalidSequence = true)
        }
    }
}
