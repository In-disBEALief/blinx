package com.beal.blinx.protocol

/** Raised for structurally invalid input; [code] matches the error codes used in the test vectors. */
class ProtocolException(val code: String, message: String) : Exception(message) {
    companion object {
        const val NOT_BLINX = "not_blinx"
        const val UNSUPPORTED_VERSION = "unsupported_version"
        const val UNSUPPORTED_CIPHER = "unsupported_cipher"
        const val MALFORMED = "malformed"
        const val INTEGRITY = "integrity"
    }
}

internal fun fail(code: String, message: String): Nothing = throw ProtocolException(code, message)
