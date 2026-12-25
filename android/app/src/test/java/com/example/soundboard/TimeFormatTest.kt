package com.example.soundboard

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {
    @Test
    fun formatsTimecodesWithTenths() {
        assertEquals("0:00.0", TimeFormat.timecode(0))
        assertEquals("0:04.5", TimeFormat.timecode(4500))
        assertEquals("1:05.0", TimeFormat.timecode(65000))
        assertEquals("2:30.4", TimeFormat.timecode(150400))
        assertEquals("0:00.0", TimeFormat.timecode(-500))
    }

    @Test
    fun formatsMinutesAndSeconds() {
        assertEquals("0:00", TimeFormat.minutesSeconds(0))
        assertEquals("0:30", TimeFormat.minutesSeconds(30000))
        assertEquals("1:15", TimeFormat.minutesSeconds(75000))
        assertEquals("3:42", TimeFormat.minutesSeconds(222000))
    }

    @Test
    fun formatsShortClipDurations() {
        assertEquals("0.5 s", TimeFormat.durationShort(500))
        assertEquals("6.5 s", TimeFormat.durationShort(6500))
        assertEquals("30.0 s", TimeFormat.durationShort(30000))
    }
}
