package app.maparound.shared.util

/**
 * Reads JSON from its UTF-8 bytes as it goes, without a tree of objects: for big files read once
 * (public transport's feed: 14 MB, a million numbers). The caller knows the file's shape and asks
 * for its values in their order. Throws [IllegalArgumentException] where it isn't JSON.
 */
class JsonBytes(private val b: ByteArray) {
    private var pos = 0

    /** What comes next: '{', '[', '"', 'n' (null), 't' or 'f', a digit or '-'; 0 at the end. */
    fun peek(): Char {
        space()
        return if (pos < b.size) (b[pos].toInt() and 0xFF).toChar() else '\u0000'
    }

    fun beginObject() = expect('{')

    fun beginArray() = expect('[')

    /**
     * Whether the array or object goes on with another value (the comma before it is passed);
     * false at its end, which is passed too.
     */
    fun hasNext(): Boolean {
        space()
        if (pos >= b.size) fail("the end")
        when (b[pos].toInt().toChar()) {
            ']', '}' -> {
                pos++
                return false
            }
            ',' -> pos++
        }
        return true
    }

    /** An object's next key, or null at its end. */
    fun nextName(): String? {
        if (!hasNext()) return null
        val s = string()
        expect(':')
        return s
    }

    /** A null, passed; false (and nothing passed) for anything else. */
    fun nextIsNull(): Boolean {
        if (peek() != 'n') return false
        literal("null")
        return true
    }

    fun string(): String {
        expect('"')
        val start = pos
        var escaped = false
        while (true) {
            if (pos >= b.size) fail("a string's end")
            val c = b[pos]
            if (c == QUOTE) break
            if (c == BACKSLASH) {
                escaped = true
                pos += 2
            } else {
                pos++
            }
        }
        val end = pos++
        return if (escaped) unescape(b.decodeToString(start, end)) else b.decodeToString(start, end)
    }

    /** A string, or null for null. */
    fun stringOrNull(): String? = if (nextIsNull()) null else string()

    fun long(): Long {
        space()
        val start = pos
        val negative = pos < b.size && b[pos] == MINUS
        if (negative) pos++
        var v = 0L
        val digits = pos
        while (pos < b.size) {
            val d = b[pos] - ZERO
            if (d !in 0..9) break
            v = v * 10 + d
            pos++
        }
        if (pos == digits) fail("a number")
        if (pos < b.size && b[pos].toInt().toChar().let { it == '.' || it == 'e' || it == 'E' }) {
            // Written with a fraction or an exponent.
            pos = start
            return double().toLong()
        }
        return if (negative) -v else v
    }

    fun int(): Int = long().toInt()

    fun double(): Double {
        space()
        val start = pos
        while (pos < b.size && b[pos].toInt().toChar().let { it in '0'..'9' || it == '-' || it == '+' || it == '.' || it == 'e' || it == 'E' }) pos++
        if (pos == start) fail("a number")
        return b.decodeToString(start, pos).toDouble()
    }

    /** Passes the next value, whatever it is. */
    fun skip() {
        when (peek()) {
            '{' -> {
                beginObject()
                while (nextName() != null) skip()
            }
            '[' -> {
                beginArray()
                while (hasNext()) skip()
            }
            '"' -> string()
            't' -> literal("true")
            'f' -> literal("false")
            'n' -> literal("null")
            else -> double()
        }
    }

    private fun space() {
        while (pos < b.size) {
            when (b[pos].toInt()) {
                0x20, 0x0A, 0x0D, 0x09 -> pos++
                else -> return
            }
        }
    }

    private fun expect(c: Char) {
        space()
        if (pos >= b.size || b[pos].toInt().toChar() != c) fail("'$c'")
        pos++
    }

    private fun literal(word: String) {
        space()
        for (c in word) {
            if (pos >= b.size || b[pos].toInt().toChar() != c) fail(word)
            pos++
        }
    }

    private fun fail(wanted: String): Nothing = throw IllegalArgumentException("JSON: $wanted expected at byte $pos")

    private fun unescape(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i + 1 >= s.length) {
                out.append(c)
                i++
                continue
            }
            val e = s[i + 1]
            i += 2
            when (e) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'u' -> {
                    // A surrogate pair comes as two of these, which make the pair again.
                    out.append(s.substring(i, minOf(i + 4, s.length)).toIntOrNull(16)?.toChar() ?: '?')
                    i += 4
                }
                else -> out.append(e) // " \ /
            }
        }
        return out.toString()
    }

    private companion object {
        const val QUOTE = '"'.code.toByte()
        const val BACKSLASH = '\\'.code.toByte()
        const val MINUS = '-'.code.toByte()
        const val ZERO = '0'.code.toByte()
    }
}
