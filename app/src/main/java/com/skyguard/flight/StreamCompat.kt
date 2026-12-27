package com.skyguard.flight

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Reads at most [maxBytes] from this stream (compatible with API 29+, replacing API 33 readNBytes). */
internal fun InputStream.readUpTo(maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var remaining = maxBytes
    while (remaining > 0) {
        val read = read(buf, 0, minOf(buf.size, remaining))
        if (read <= 0) break
        out.write(buf, 0, read)
        remaining -= read
    }
    return out.toByteArray()
}
