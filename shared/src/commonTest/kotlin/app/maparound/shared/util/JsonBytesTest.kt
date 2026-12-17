package app.maparound.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonBytesTest {
    private fun reader(s: String) = JsonBytes(s.encodeToByteArray())

    @Test
    fun valuesInTheirOrder() {
        val r = reader(""" { "a" : [1, -2, 3.5e1, 7.25, "x", null, true], "b": "ש\"ב", "c": {} } """)
        r.beginObject()
        assertEquals("a", r.nextName())
        r.beginArray()
        assertTrue(r.hasNext())
        assertEquals(1, r.int())
        assertTrue(r.hasNext())
        assertEquals(-2L, r.long())
        assertTrue(r.hasNext())
        assertEquals(35L, r.long())
        assertTrue(r.hasNext())
        assertEquals(7.25, r.double())
        assertTrue(r.hasNext())
        assertEquals("x", r.stringOrNull())
        assertTrue(r.hasNext())
        assertNull(r.stringOrNull())
        assertTrue(r.hasNext())
        assertEquals('t', r.peek())
        r.skip()
        assertFalse(r.hasNext())
        assertEquals("b", r.nextName())
        assertEquals("ש\"ב", r.string())
        assertEquals("c", r.nextName())
        r.beginObject()
        assertNull(r.nextName())
        assertNull(r.nextName())
    }

    @Test
    fun escapes() {
        assertEquals("a\\b/c\n\tא😀", reader(""""a\\b\/c\n\tא😀"""").string())
        // A polyline with a backslash and a quote in it.
        assertEquals("_p~i\\F\"", reader(""""_p~i\\F\""""").string())
    }

    @Test
    fun skipsWhatsNotAsked() {
        val r = reader("""{"x": {"y": [1, {"z": "]"}], "w": "}"}, "k": 5}""")
        r.beginObject()
        assertEquals("x", r.nextName())
        r.skip()
        assertEquals("k", r.nextName())
        assertEquals(5, r.int())
        assertNull(r.nextName())
    }

    @Test
    fun notJson() {
        assertFailsWith<IllegalArgumentException> { reader("[1, 2").apply { beginArray(); hasNext(); int(); hasNext(); int(); hasNext() } }
        assertFailsWith<IllegalArgumentException> { reader("{\"a\" 1}").apply { beginObject(); nextName() } }
        assertFailsWith<IllegalArgumentException> { reader("\"open").string() }
    }
}
