package com.beal.blinx.scan

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import zxingcpp.BarcodeReader

/**
 * Decodes QR codes from camera frames with zxing-cpp and reports their raw bytes.
 * Runs on the analysis executor; with STRATEGY_KEEP_ONLY_LATEST frames are dropped, never queued.
 */
class QrFrameAnalyzer(
    private val onFrame: (payloads: List<ByteArray>, decodeMillis: Long) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = BarcodeReader(
        BarcodeReader.Options().apply {
            formats = setOf(BarcodeReader.Format.QR_CODE)
            tryRotate = false // QR finder patterns are rotation-invariant already
            tryInvert = false // we only ever display dark-on-light
        },
    )

    override fun analyze(image: ImageProxy) {
        val start = System.nanoTime()
        val results = try {
            reader.read(image)
        } finally {
            image.close()
        }
        onFrame(results.mapNotNull { it.bytes }, (System.nanoTime() - start) / 1_000_000)
    }
}
