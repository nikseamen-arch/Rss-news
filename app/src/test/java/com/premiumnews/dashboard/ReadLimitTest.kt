package com.premiumnews.dashboard

import com.premiumnews.dashboard.domain.readUpTo
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadLimitTest {
    private val data = ByteArray(50_000) { it.toByte() }

    /** Сеть отдаёт данные кусками. */
    private fun slow() = object : InputStream() {
        private var at = 0
        override fun read() = if (at < data.size) data[at++].toInt() and 255 else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int = if (at >= data.size) -1 else super.read(b, off, minOf(len, 700))
    }

    @Test fun readsEverythingBelowLimit() = assertArrayEquals(data, slow().readUpTo(60_000))
    @Test fun stopsAtLimit() = assertEquals(20_001, slow().readUpTo(20_001).size)
    @Test fun emptyStream() = assertEquals(0, ByteArray(0).inputStream().readUpTo(10).size)
}
