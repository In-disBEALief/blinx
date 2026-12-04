package com.beal.blinx.qr

import com.beal.blinx.settings.QrErrorCorrection
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder

/** Encodes binary frames as QR codes in byte mode. Pure JVM (no Android) so it can be unit-tested. */
object QrEncoder {
    /**
     * Returns the module matrix (no quiet zone); `get(x, y) == 1` is a dark module.
     *
     * ZXing takes a String, so bytes are mapped 1:1 through ISO-8859-1, which is also ZXing's default
     * byte-mode charset: no ECI segment is emitted and the reader gets the original bytes. Byte mode
     * is guaranteed because frames start with 0xB1, which is neither numeric nor alphanumeric.
     */
    fun encode(frame: ByteArray, ecc: QrErrorCorrection): ByteMatrix =
        Encoder.encode(String(frame, Charsets.ISO_8859_1), ErrorCorrectionLevel.valueOf(ecc.name), null).matrix
}
