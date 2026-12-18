package app.maparound.search

import app.maparound.shared.util.nfd
import okio.FileHandle

// Plain Kotlin: a map's search index, as my-pipeline's SEARCH_INDEX.md describes it (format 1).
// Unit-tested against a file written as the pipeline writes it, and against a real one.

/**
 * A map's search index (`<map>.<size>.search`): every named thing of the map's region (places,
 * POIs, streets, areas, trails) and its streets' house numbers, found by the words of their names.
 * It's read from the file while searching: only its header, its kinds and where its words' blocks
 * start are kept. Not thread safe (one search at a time); [close] closes the file.
 */
class SearchIndex private constructor(private val file: FileHandle) : AutoCloseable {
    /** A named thing: [where] is its settlement's entry; [numbers]: it's a street with house numbers. */
    class Entry(
        val id: Int,
        internal val nameAt: Long,
        val kind: String,
        val rank: Int,
        val numbers: Boolean,
        val hasEle: Boolean,
        val lat: Double,
        val lon: Double,
        val where: Int?,
    )

    /** A house number of a street, where the house is. */
    data class House(val number: String, val lat: Double, val lon: Double)

    /**
     * A thing a query found: the [house] its number named, if any; [own] the query's words its own
     * names have (the others are its settlement's, or the house number); [loose]: a word was one
     * letter off.
     */
    class Hit(val entry: Entry, val house: House?, val own: List<String>, val loose: Boolean)

    private val sections = HashMap<String, LongArray>()
    private val kinds: List<String>
    val entries: Int
    private val blocks: Int
    private val blockAt: LongArray
    private val tokensEnd: Long
    private val postAt: Long
    private val postSize: Long

    init {
        val head = read(0, 12)
        require(head.copyOfRange(0, 8).decodeToString() == MAGIC) { "Not a search index" }
        require(u16(head, 8) == FORMAT) { "Search index format ${u16(head, 8)}" }
        val count = u16(head, 10)
        val table = read(12, 12 * count)
        for (i in 0 until count) {
            val tag = table.copyOfRange(12 * i, 12 * i + 4).decodeToString()
            sections[tag] = longArrayOf(u32(table, 12 * i + 4), u32(table, 12 * i + 8))
        }
        val kind = whole("KIND")
        val c = Cursor(kind)
        kinds = List(c.varint().toInt()) { val n = c.varint().toInt(); c.string(n) }
        entries = (section("ENTR")[1] / ENTRY).toInt()
        val t = section("TOKN")
        val th = read(t[0], 8)
        blocks = u32(th, 4).toInt()
        val starts = read(t[0] + 8, 4 * blocks)
        val first = t[0] + 8 + 4L * blocks
        blockAt = LongArray(blocks) { first + u32(starts, 4 * it) }
        tokensEnd = t[0] + t[1]
        postAt = section("POST")[0]
        postSize = section("POST")[1]
    }

    override fun close() = file.close()

    // ---- entries -----------------------------------------------------------------------------------

    fun entry(i: Int): Entry {
        val b = read(section("ENTR")[0] + ENTRY.toLong() * i, ENTRY)
        val where = u32(b, 16)
        return Entry(
            i, u32(b, 0), kinds.getOrElse(u16(b, 4)) { "" }, b[6].toInt() and 0xFF,
            numbers = (b[7].toInt() and 1) != 0, hasEle = (b[7].toInt() and 2) != 0,
            lat = i32(b, 8) / 1e6, lon = i32(b, 12) / 1e6, where = if (where == 0L) null else (where - 1).toInt(),
        )
    }

    /** Its names as a mapsforge map keeps them: "local\ren\bEnglish\r…". */
    fun name(e: Entry): String {
        val at = section("NAME")[0] + e.nameAt
        val head = read(at, minOf(5L, section("NAME")[0] + section("NAME")[1] - at).toInt())
        val c = Cursor(head)
        val n = c.varint().toInt()
        return read(at + c.pos, n).decodeToString()
    }

    /** Its height, metres, when it has one. */
    fun ele(e: Entry): Int? {
        if (!e.hasEle) return null
        val at = find("ELEV", 6, e.id) ?: return null
        val b = read(at + 4, 2)
        return ((b[0].toInt() shl 8) or (b[1].toInt() and 0xFF)).toShort().toInt()
    }

    /** A street's house numbers, in order. */
    fun houses(e: Entry): List<House> {
        if (!e.numbers) return emptyList()
        val at = find("STRT", 8, e.id) ?: return emptyList()
        val nums = section("NUMS")
        val from = nums[0] + u32(read(at + 4, 4), 0)
        // A street's numbers: their count, then each a few bytes; read in pieces until they're all in.
        var size = 4096
        while (true) {
            val b = read(from, minOf(size.toLong(), nums[0] + nums[1] - from).toInt())
            val out = runCatching { houses(b, e) }.getOrNull()
            if (out != null || from + size >= nums[0] + nums[1]) return out ?: emptyList()
            size *= 4
        }
    }

    private fun houses(b: ByteArray, e: Entry): List<House> {
        val c = Cursor(b)
        var lat = kotlin.math.round(e.lat * 1e6).toLong()
        var lon = kotlin.math.round(e.lon * 1e6).toLong()
        return List(c.varint().toInt()) {
            val n = c.varint().toInt()
            val text = c.string(n)
            lat += unzig(c.varint())
            lon += unzig(c.varint())
            House(text, lat / 1e6, lon / 1e6)
        }
    }

    /** Where entry [i]'s record is in a section of records that start with their entry, by entry. */
    private fun find(tag: String, size: Int, i: Int): Long? {
        val s = sections[tag] ?: return null
        var lo = 0L
        var hi = s[1] / size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (u32(read(s[0] + size * mid, 4), 0) < i) lo = mid + 1 else hi = mid
        }
        return if (lo < s[1] / size && u32(read(s[0] + size * lo, 4), 0) == i.toLong()) s[0] + size * lo else null
    }

    // ---- words -------------------------------------------------------------------------------------

    /** A block's words, each with where its entries are in POST. */
    private fun block(b: Int): List<Pair<ByteArray, Long>> {
        val end = if (b + 1 < blocks) blockAt[b + 1] else tokensEnd
        val c = Cursor(read(blockAt[b], (end - blockAt[b]).toInt()))
        val out = ArrayList<Pair<ByteArray, Long>>(TOKENS_PER_BLOCK)
        var prev = ByteArray(0)
        while (c.pos < c.b.size) {
            val shared = c.varint().toInt()
            val n = c.varint().toInt()
            val tok = prev.copyOfRange(0, shared) + c.bytes(n)
            out += tok to c.varint()
            prev = tok
        }
        return out
    }

    /** The words starting with [prefix] (UTF-8), with where their entries are; [after]: where the next word's are. */
    private fun wordsStarting(prefix: ByteArray, each: (ByteArray, Long) -> Unit): Long? {
        // The last block whose first word is before the prefix: its words may start with it.
        var lo = 0
        var hi = blocks
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (compare(block(mid).first().first, prefix) < 0) lo = mid + 1 else hi = mid
        }
        for (b in maxOf(0, lo - 1) until blocks) {
            for ((tok, post) in block(b)) {
                if (startsWith(tok, prefix)) each(tok, post)
                else if (compare(tok, prefix) > 0) return post
            }
        }
        return null
    }

    /** The entries with a word starting with [word] (one of [words]'), as a set of entry numbers. */
    fun starting(word: String): Ids {
        val posts = ArrayList<Long>()
        val next = wordsStarting(word.encodeToByteArray()) { _, post -> posts += post }
        return postings(posts, next)
    }

    /**
     * The entries with a word that starts like [word], one letter off: a letter wrong, missing, one
     * too many, or two swapped ("jerusalm", "dizengof"). The same first letter, as people rarely
     * get that wrong.
     */
    fun nearly(word: String): Ids {
        val posts = ArrayList<Long>()
        val first = word.substring(0, if (word[0].isHighSurrogate() && word.length > 1) 2 else 1)
        wordsStarting(first.encodeToByteArray()) { tok, post ->
            if (posts.size < MAX_LOOSE_WORDS && oneOff(word, tok.decodeToString())) posts += post
        }
        return postings(posts, null)
    }

    /**
     * The entries of the lists at [posts] (offsets in POST, in rising order as the pipeline writes
     * them), read at once up to [next], the list after them (else POST's end).
     */
    private fun postings(posts: List<Long>, next: Long?): Ids {
        val ids = Ids(entries)
        if (posts.isEmpty()) return ids
        val from = posts.minOrNull()!!
        val ordered = posts.zipWithNext().all { (a, b) -> a < b }
        val end = next?.takeIf { ordered && it > posts.last() } ?: postSize
        if (ordered && end - from <= MAX_SPAN) {
            val span = read(postAt + from, (end - from).toInt())
            for (p in posts) readList(Cursor(span, (p - from).toInt()), ids)
        } else {
            // Not in order, or too many at once: each list on its own.
            for (p in posts) {
                val head = Cursor(read(postAt + p, minOf(5L, postSize - p).toInt()))
                val count = head.varint()
                val size = minOf(head.pos + 5 * count, postSize - p)
                readList(Cursor(read(postAt + p, size.toInt())), ids)
            }
        }
        return ids
    }

    private fun readList(c: Cursor, into: Ids) {
        var last = -1L
        repeat(c.varint().toInt()) {
            last += c.varint() + 1
            if (last < entries) into.add(last.toInt())
        }
    }

    // ---- searching ---------------------------------------------------------------------------------

    /**
     * The things whose names have every word of [query] (each word the start of one of theirs);
     * or their settlement has it ("Herzl Haifa"); or, a number, it's a house number of the street
     * ("Herzl 12 Haifa": the hit is that house). A word of [LOOSE_FROM] letters or more that
     * starts none is taken one letter off ([nearly]). The most important first, at most [max].
     */
    fun search(query: String, max: Int = 300, isActive: () -> Boolean = { true }): List<Hit> {
        val ws = words(query).distinct()
        if (ws.isEmpty()) return emptyList()
        var loose = false
        val sets = ws.map { w ->
            val s = starting(w)
            if (s.isEmpty() && w.length >= LOOSE_FROM && !w.all { it.isDigit() }) nearly(w).also { loose = !it.isEmpty() || loose } else s
        }
        val any = Ids(entries)
        for (s in sets) any.addAll(s)
        val out = ArrayList<Hit>()
        var i = any.next(0)
        var checked = 0
        while (i >= 0 && out.size < max) {
            if (++checked % 256 == 0 && !isActive()) break
            var e: Entry? = null
            var house: House? = null
            val own = ArrayList<String>()
            var ok = true
            for ((k, w) in ws.withIndex()) {
                if (sets[k].has(i)) { own += w; continue }
                val entry = e ?: entry(i).also { e = it }
                val where = entry.where
                if (where != null && sets[k].has(where)) continue
                if (house == null && entry.numbers && w.all { it.isDigit() || it.isLetter() } && w.any { it.isDigit() }) {
                    house = houses(entry).firstOrNull { normalize(it.number) == w }
                    if (house != null) continue
                }
                ok = false
                break
            }
            if (ok && own.isNotEmpty()) out += Hit(e ?: entry(i), house, own, loose)
            i = any.next(i + 1)
        }
        return out
    }

    // ---- reading -----------------------------------------------------------------------------------

    private fun section(tag: String): LongArray = sections[tag] ?: throw IllegalArgumentException("No $tag in the search index")

    private fun whole(tag: String): ByteArray = section(tag).let { read(it[0], it[1].toInt()) }

    private fun read(at: Long, n: Int): ByteArray {
        val b = ByteArray(n)
        var done = 0
        while (done < n) {
            val got = file.read(at + done, b, done, n - done)
            if (got <= 0) throw IllegalStateException("The search index ends early")
            done += got
        }
        return b
    }

    /** Reads varints and strings along a byte array. */
    private class Cursor(val b: ByteArray, var pos: Int = 0) {
        fun varint(): Long {
            var n = 0L
            var shift = 0
            while (true) {
                val c = b[pos++].toInt() and 0xFF
                n = n or ((c and 0x7F).toLong() shl shift)
                if (c < 0x80) return n
                shift += 7
            }
        }

        fun bytes(n: Int): ByteArray = b.copyOfRange(pos, pos + n).also { pos += n }

        fun string(n: Int): String = bytes(n).decodeToString()
    }

    /** A set of entry numbers. */
    class Ids(size: Int) {
        private val bits = LongArray((size + 63) / 64)

        fun add(i: Int) { bits[i ushr 6] = bits[i ushr 6] or (1L shl (i and 63)) }

        fun has(i: Int): Boolean = i ushr 6 < bits.size && (bits[i ushr 6] and (1L shl (i and 63))) != 0L

        fun addAll(o: Ids) { for (k in bits.indices) bits[k] = bits[k] or o.bits[k] }

        fun isEmpty(): Boolean = bits.all { it == 0L }

        /** The first number from [from] on that's in it; -1 when none. */
        fun next(from: Int): Int {
            var k = from ushr 6
            if (k >= bits.size) return -1
            var w = bits[k] and (-1L shl (from and 63))
            while (true) {
                if (w != 0L) return (k shl 6) + w.countTrailingZeroBits()
                if (++k >= bits.size) return -1
                w = bits[k]
            }
        }
    }

    companion object {
        const val FORMAT = 1
        private const val MAGIC = "MASEARCH"
        private const val ENTRY = 20
        private const val TOKENS_PER_BLOCK = 32

        /** Query words this long or longer may be one letter off. */
        const val LOOSE_FROM = 5

        /** At most this many words one letter off a query word. */
        private const val MAX_LOOSE_WORDS = 64

        /** Entry lists read in one piece up to this many bytes. */
        private const val MAX_SPAN = 4L shl 20

        /** Opens the index at [path] (throws when it isn't one, or of another format). */
        fun open(path: String): SearchIndex {
            val h = app.maparound.shared.openFile(path)
            return try {
                SearchIndex(h)
            } catch (e: Throwable) {
                h.close()
                throw e
            }
        }

        /**
         * A name or a query as the index's words (SEARCH_INDEX.md, "Words"): lower case, no
         * accents, Hebrew points or Arabic vowels; apostrophes and gershayim left out (צה"ל is צהל);
         * final letters as the others (ם as מ, ς as σ); anything but letters and digits between
         * words ("Tel-Aviv" is "tel aviv"). As the pipeline's normalize().
         */
        fun normalize(s: String): String {
            val d = nfd(s.lowercase())
            val out = StringBuilder(d.length)
            var i = 0
            while (i < d.length) {
                val c = d[i]
                when {
                    // A letter beyond the first 65,536 (a pair of chars): kept.
                    c.isHighSurrogate() && i + 1 < d.length && d[i + 1].isLowSurrogate() -> { out.append(c).append(d[i + 1]); i++ }
                    c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.ENCLOSING_MARK ||
                        c.category == CharCategory.COMBINING_SPACING_MARK || c in DROPPED -> {}
                    c.isLetter() || c.category == CharCategory.DECIMAL_DIGIT_NUMBER -> out.append(FINALS[c] ?: c)
                    else -> out.append(' ')
                }
                i++
            }
            return out.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        }

        fun words(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }

        private const val DROPPED = "'\"`´’‘ʼ׳״ـ"
        private val FINALS = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ', 'ς' to 'σ')

        /** Whether a start of [word] is [q] with one letter wrong, missing, extra, or two swapped. */
        internal fun oneOff(q: String, word: String): Boolean {
            val n = q.length
            // A letter wrong, or two swapped.
            if (word.length >= n) {
                val diff = (0 until n).filter { q[it] != word[it] }
                if (diff.size == 1) return true
                if (diff.size == 2 && diff[1] == diff[0] + 1 && q[diff[0]] == word[diff[1]] && q[diff[1]] == word[diff[0]]) return true
            }
            // A letter missing from [q]: the word's start is [q] with one more.
            if (word.length >= n + 1 && (0..n).any { k -> q.regionMatches(0, word, 0, k) && q.regionMatches(k, word, k + 1, n - k) }) return true
            // One letter too many in [q].
            if (word.length >= n - 1 && (0 until n).any { k -> q.regionMatches(0, word, 0, k) && q.regionMatches(k + 1, word, k, n - 1 - k) }) return true
            return false
        }

        private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

        private fun u32(b: ByteArray, at: Int): Long =
            ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
                ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

        private fun i32(b: ByteArray, at: Int): Int = u32(b, at).toInt()

        private fun unzig(n: Long): Long = (n ushr 1) xor -(n and 1)

        private fun startsWith(a: ByteArray, p: ByteArray): Boolean {
            if (a.size < p.size) return false
            for (i in p.indices) if (a[i] != p[i]) return false
            return true
        }

        /** UTF-8 bytes in order, as the words are sorted. */
        private fun compare(a: ByteArray, b: ByteArray): Int {
            for (i in 0 until minOf(a.size, b.size)) {
                val d = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (d != 0) return d
            }
            return a.size - b.size
        }
    }
}
