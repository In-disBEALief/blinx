package com.beal.blinx.qr

import com.beal.blinx.protocol.Envelope
import com.beal.blinx.protocol.FrameHeader
import com.beal.blinx.protocol.MessageEncoder
import com.beal.blinx.settings.BlinxSettings
import com.beal.blinx.settings.QrErrorCorrection
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.Mode
import com.google.zxing.qrcode.encoder.Encoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** Round-trips frames through ZXing's encoder and decoder to prove byte mode preserves every byte. */
class QrEncoderTest {
    @Test
    fun allByteValuesSurvive() {
        val frame = MessageEncoder.encode(
            Envelope(Envelope.Kind.FILE, "all.bin", "application/octet-stream", ByteArray(256) { it.toByte() }),
            chunkSize = 400,
        ).single()
        QrErrorCorrection.entries.forEach { ecc -> assertArrayEquals(frame, roundTrip(frame, ecc)) }
    }

    @Test
    fun largestChunkFitsEachEccLevel() {
        val rng = Random(7)
        QrErrorCorrection.entries.forEach { ecc ->
            val chunk = BlinxSettings.maxChunkBytes(ecc)
            val frame = MessageEncoder.encode(
                Envelope(Envelope.Kind.FILE, "x", "y", rng.nextBytes(chunk * 2)),
                chunkSize = chunk,
            ).first()
            assertEquals(FrameHeader.SIZE + chunk, frame.size)
            assertArrayEquals("ecc $ecc", frame, roundTrip(frame, ecc))
        }
    }

    @Test
    fun usesByteModeWithoutEci() {
        val frame = MessageEncoder.encode(Envelope.text("mode check"), chunkSize = 128).single()
        val code = Encoder.encode(String(frame, Charsets.ISO_8859_1), com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M, null)
        assertEquals(Mode.BYTE, code.mode)
    }

    private fun roundTrip(frame: ByteArray, ecc: QrErrorCorrection): ByteArray {
        val matrix = QrEncoder.encode(frame, ecc)
        val scale = 3
        val size = (matrix.width + 2 * QUIET_ZONE_MODULES) * scale
        val bits = BitMatrix(size)
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix.get(x, y).toInt() == 1) {
                bits.setRegion((x + QUIET_ZONE_MODULES) * scale, (y + QUIET_ZONE_MODULES) * scale, scale, scale)
            }
        }
        val result = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(BitMatrixSource(bits))),
            mapOf(DecodeHintType.PURE_BARCODE to true),
        )
        @Suppress("UNCHECKED_CAST")
        val segments = result.resultMetadata[ResultMetadataType.BYTE_SEGMENTS] as List<ByteArray>
        return segments.fold(ByteArray(0)) { acc, s -> acc + s }
    }

    /** Presents a BitMatrix as a luminance image (black = 0). */
    private class BitMatrixSource(private val bits: BitMatrix) :
        com.google.zxing.LuminanceSource(bits.width, bits.height) {
        override fun getRow(y: Int, row: ByteArray?): ByteArray =
            (row ?: ByteArray(width)).also { r -> for (x in 0 until width) r[x] = lum(x, y) }

        override fun getMatrix(): ByteArray = ByteArray(width * height) { lum(it % width, it / width) }

        private fun lum(x: Int, y: Int): Byte = if (bits[x, y]) 0 else 0xFF.toByte()
    }
}
