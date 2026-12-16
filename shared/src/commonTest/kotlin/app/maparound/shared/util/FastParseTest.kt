package app.maparound.shared.util

import kotlinx.datetime.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The quick reader of GPX's times gives what the general parser gives. */
class FastParseTest {
    private fun general(s: String): Long? = runCatching { Instant.parse(s.trim()).toEpochMilliseconds() }.getOrNull()

    @Test
    fun usualTimesAsTheGeneralParserReadsThem() {
        val r = Random(7)
        repeat(20_000) {
            // 1600 to 2400, whole seconds or with 1 to 9 decimals.
            val ms = r.nextLong(-11_676_096_000_000L, 13_574_563_200_000L)
            val whole = Instant.fromEpochMilliseconds(ms - ms.mod(1000L)).toString()
            assertEquals(general(whole), utcTime(whole), whole)
            val digits = r.nextInt(1, 10)
            val fraction = (1..digits).joinToString("") { r.nextInt(10).toString() }
            val withFraction = whole.dropLast(1) + "." + fraction + "Z"
            assertEquals(general(withFraction), utcTime(withFraction), withFraction)
            assertEquals(general(withFraction), parseIsoTime(withFraction), withFraction)
        }
    }

    @Test
    fun otherFormsAreLeftToTheGeneralParser() {
        for (s in listOf(
            "2024-02-29T23:59:59Z", "2023-02-28T00:00:00Z", "2000-02-29T12:00:00Z", "1970-01-01T00:00:00Z",
            "1969-12-31T23:59:59.999Z", "2024-12-31T23:59:59.9999999Z",
        )) assertEquals(general(s), utcTime(s), s)
        for (s in listOf(
            "2023-02-29T00:00:00Z", "2024-04-31T00:00:00Z", "2024-13-01T00:00:00Z", "2024-05-01T24:00:00Z",
            "2024-05-01T08:60:00Z", "2024-05-01T08:30:60Z", "2024-05-01T08:30:00.Z", "2024-05-01T08:30:00.1234567890Z",
            "2024-05-01T08:30:00+02:00", "2024-05-01 08:30:00Z", "2024-05-01T08:30:00z", " 2024-05-01T08:30:00Z", "2024-5-01T08:30:00Z", "",
        )) assertNull(utcTime(s), s)
        // Those the general parser reads, it still reads.
        assertEquals(general("2024-05-01T08:30:00+02:00"), parseIsoTime("2024-05-01T08:30:00+02:00"))
        assertEquals(general("2024-05-01T08:30:00Z"), parseIsoTime(" 2024-05-01T08:30:00Z "))
        assertNull(parseIsoTime("2023-02-29T00:00:00Z"))
    }
}
