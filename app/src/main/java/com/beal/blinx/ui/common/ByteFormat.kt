package com.beal.blinx.ui.common

import java.util.Locale

/** Binary units (1 KB = 1024 B) so limits read as 256 KB / 1 MB rather than Android's decimal 262 kB. */
fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val text = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.US, "%.1f", value)
    return "$text ${units[unit]}"
}
