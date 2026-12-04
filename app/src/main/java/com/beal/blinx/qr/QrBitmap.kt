package com.beal.blinx.qr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.qrcode.encoder.ByteMatrix

/** Standard QR quiet zone, in modules. */
const val QUIET_ZONE_MODULES = 4

/**
 * Renders one pixel per module (plus quiet zone). The UI scales it up with nearest-neighbour
 * filtering, which keeps edges crisp and makes rendering a few microseconds per frame.
 */
fun ByteMatrix.toBitmap(): Bitmap {
    val size = width + 2 * QUIET_ZONE_MODULES
    val pixels = IntArray(size * size) { Color.WHITE }
    for (y in 0 until height) {
        val row = (y + QUIET_ZONE_MODULES) * size + QUIET_ZONE_MODULES
        for (x in 0 until width) {
            if (get(x, y).toInt() == 1) pixels[row + x] = Color.BLACK
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
