package app.maparound.shared.util

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** Milliseconds since 1970 (`System.currentTimeMillis()`). */
fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

/** ISO 8601 UTC time as GPX uses it: "2024-05-01T08:30:00Z" (milliseconds only when not zero). */
fun isoTime(epochMs: Long): String = Instant.fromEpochMilliseconds(epochMs).toString()

/** Milliseconds since 1970 from an ISO 8601 time ("…Z" or with an offset); null if it isn't one. */
fun parseIsoTime(s: String): Long? = utcTime(s) ?: runCatching { Instant.parse(s.trim()).toEpochMilliseconds() }.getOrNull()

/**
 * The usual GPX time, "2024-05-01T08:30:00Z" or with a fraction ("…:00.123Z"), read at once: a
 * track has one per point, and the general parser took as long as the rest of the file. Null
 * for any other form (and for dates that don't exist), which the general parser then reads.
 */
internal fun utcTime(s: String): Long? {
    val n = s.length
    if (n < 20 || s[4] != '-' || s[7] != '-' || s[10] != 'T' || s[13] != ':' || s[16] != ':' || s[n - 1] != 'Z') return null
    fun num(from: Int, to: Int): Int {
        var v = 0
        for (i in from until to) {
            val d = s[i] - '0'
            if (d !in 0..9) return -1
            v = v * 10 + d
        }
        return v
    }
    val year = num(0, 4)
    val month = num(5, 7)
    val day = num(8, 10)
    val hour = num(11, 13)
    val minute = num(14, 16)
    val second = num(17, 19)
    val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    val monthDays = if (month == 2) (if (leap) 29 else 28) else if (month == 4 || month == 6 || month == 9 || month == 11) 30 else 31
    if (year < 0 || month !in 1..12 || day !in 1..monthDays || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
    var ms = 0
    if (n > 20) {
        // A fraction: 1 to 9 digits, of which milliseconds keep the first 3.
        if (s[19] != '.' || n - 21 !in 1..9) return null
        val digits = num(20, n - 1)
        if (digits < 0) return null
        ms = (0 until 3).fold(0) { v, i -> v * 10 + if (20 + i < n - 1) s[20 + i] - '0' else 0 }
    }
    // Days since 1970-01-01 (the proleptic Gregorian calendar, years from March).
    val y = if (month <= 2) year - 1 else year
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val doy = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
    val days = era * 146_097L + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    return ((days * 24 + hour) * 60 + minute) * 60_000 + second * 1000L + ms
}

/** This year (UTC). */
fun currentYear(): Int = isoTime(nowMillis()).take(4).toInt()
