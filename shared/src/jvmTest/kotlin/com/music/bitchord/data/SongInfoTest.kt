package com.music.bitchord.data

import kotlin.test.Test
import kotlin.test.assertEquals

class SongInfoTest {
    @Test fun compactsRawCounts() {
        val sep = java.text.DecimalFormatSymbols.getInstance().decimalSeparator
        assertEquals("0", compactCount("0"))
        assertEquals("999", compactCount("999"))
        assertEquals("1K", compactCount("1000"))
        assertEquals("1${sep}2K", compactCount("1299"))
        assertEquals("100K", compactCount("100456"))
        assertEquals("999K", compactCount("999999"))
        assertEquals("2${sep}3M", compactCount("2345678"))
        assertEquals("1${sep}5B", compactCount("1500000000"))
        assertEquals("1.2K", compactCount("1.2K"))
    }
}
