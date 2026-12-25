package com.example.soundboard

import java.util.Locale
import kotlin.math.roundToInt

/** Human-readable time formatting shared across clip selection and trimming UI. */
internal object TimeFormat {
    /** Formats milliseconds as m:ss.t (e.g. 0:04.5, 1:12.0). */
    fun timecode(ms: Int): String {
        val clamped = ms.coerceAtLeast(0)
        val totalTenths = (clamped / 100.0).roundToInt()
        val tenths = totalTenths % 10
        val totalSeconds = totalTenths / 10
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%d:%02d.%d", minutes, seconds, tenths)
    }

    /** Formats milliseconds as m:ss (e.g. 0:30, 2:15). */
    fun minutesSeconds(ms: Int): String {
        val totalSeconds = (ms.coerceAtLeast(0) / 1000.0).roundToInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    /** Formats a clip duration in tenths of a second (e.g. 6.5 s). */
    fun durationShort(ms: Int): String {
        val tenths = (ms.coerceAtLeast(0) / 100.0).roundToInt()
        return String.format(Locale.US, "%.1f s", tenths / 10.0)
    }
}
