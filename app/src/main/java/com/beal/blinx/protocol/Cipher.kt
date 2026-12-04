package com.beal.blinx.protocol

import java.security.MessageDigest

/** Seals the envelope as a whole. Every cipher appends a [TAG_SIZE]-byte authentication tag. */
enum class Cipher(val id: Int) {
    /** No confidentiality; a truncated SHA-256 over aad ‖ plaintext still detects corruption. */
    NONE(0x00) {
        override fun seal(aad: ByteArray, plaintext: ByteArray): ByteArray = plaintext + noneTag(aad, plaintext)

        override fun open(aad: ByteArray, sealed: ByteArray): ByteArray {
            if (sealed.size < TAG_SIZE) fail(ProtocolException.INTEGRITY, "sealed data shorter than tag")
            val plaintext = sealed.copyOfRange(0, sealed.size - TAG_SIZE)
            val tag = sealed.copyOfRange(sealed.size - TAG_SIZE, sealed.size)
            if (!MessageDigest.isEqual(tag, noneTag(aad, plaintext))) {
                fail(ProtocolException.INTEGRITY, "integrity check failed")
            }
            return plaintext
        }
    };

    // AES_256_GCM(0x01) and CHACHA20_POLY1305(0x02) arrive in phase 5.

    abstract fun seal(aad: ByteArray, plaintext: ByteArray): ByteArray
    abstract fun open(aad: ByteArray, sealed: ByteArray): ByteArray

    companion object {
        const val TAG_SIZE = 16

        fun fromId(id: Int): Cipher? = entries.find { it.id == id }

        private fun noneTag(aad: ByteArray, plaintext: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").run {
                update(aad)
                update(plaintext)
                digest().copyOf(TAG_SIZE)
            }
    }
}
