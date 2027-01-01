package com.premiumnews.dashboard.domain

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Не больше limit байт из потока. Замена readNBytes, которого нет до Android 13. */
fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
