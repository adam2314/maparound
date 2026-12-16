package app.maparound.shared.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** On the JVM (Android), the quick number reader takes what toDoubleOrNull takes, and nothing else. */
class ParseDoubleTest {
    @Test
    fun numbersAsToDoubleOrNullReadsThem() {
        for (s in listOf(
            "31.7683", "-81.38", "+5", ".5", "5.", "1e3", "1E-7", "-0", "0", "812,4", "NaN", "-Infinity", "Infinity",
            "", " ", " 12 ", "1d", "1f", "0x1p3", "1_000", "abc", "1.2.3", "--1", "1e", "e3", "١٢",
        )) assertEquals("\"$s\"", s.toDoubleOrNull(), parseDoubleOrNull(s))
    }
}
