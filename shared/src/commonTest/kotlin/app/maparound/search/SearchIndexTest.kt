package app.maparound.search

import app.maparound.i18n.I18n
import app.maparound.routing.GeoPoint
import app.maparound.shared.fileSystem
import app.maparound.shared.tempDir
import okio.Path.Companion.toPath
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalEncodingApi::class)
class SearchIndexTest {
    private val file = "${tempDir.trimEnd('/', '\\')}/maparound-index-${kotlin.random.Random.nextInt(1_000_000)}.search"

    @AfterTest fun tearDown() {
        I18n.apply("en")
        runCatching { fileSystem.delete(file.toPath()) }
    }

    private fun index(): SearchIndex {
        if (!fileSystem.exists(file.toPath())) fileSystem.write(file.toPath()) { write(Base64.decode(WRITTEN)) }
        return SearchIndex.open(file)
    }

    private fun ids(idx: SearchIndex, q: String) = idx.search(q).map { it.entry.id }

    @Test fun wordsAreMadeAsThePipelineMakesThem() {
        assertEquals("tel aviv yafo", SearchIndex.normalize("Tel-Aviv–Yafo"))
        assertEquals("צהל", SearchIndex.normalize("צה\"ל"))
        assertEquals("ירושלימ", SearchIndex.normalize("ירושלים"))
        assertEquals("שלומ", SearchIndex.normalize("שָׁלוֹם"))
        assertEquals("cafe creme", SearchIndex.normalize("Café Crème"))
        assertEquals("οδοσ", SearchIndex.normalize("ΟΔΟΣ"))
        assertEquals("haari 12", SearchIndex.normalize("Ha'Ari, 12"))
    }

    @Test fun theIndexIsRead() = index().use { idx ->
        assertEquals(59, idx.entries)
        val haifa = idx.entry(0)
        assertEquals("place=city", haifa.kind)
        assertEquals("חיפה\ren\bHaifa\rar\bحيفا", idx.name(haifa))
        assertEquals(32.794, haifa.lat, 1e-6)
        assertNull(haifa.where)
        val herzl = idx.entry(3)
        assertEquals(0, herzl.where)
        assertEquals(listOf("10", "12", "12א"), idx.houses(herzl).map { it.number })
        assertEquals(32.8123, idx.houses(herzl)[1].lat, 1e-6)
        assertEquals(1208, idx.ele(idx.entry(5)))
        assertNull(idx.ele(haifa))
    }

    @Test fun aStreetIsFoundWithItsTownAndHouseNumber() = index().use { idx ->
        for (q in listOf("Herzl 12 Haifa", "הרצל 12 חיפה", "haifa herzl 12")) {
            val hits = idx.search(q)
            assertEquals(listOf(3), hits.map { it.entry.id }, q)
            assertEquals("12", hits[0].house?.number)
            assertEquals(listOf("herzl", "הרצל").first { it in SearchIndex.words(q) }, hits[0].own.single())
        }
        // Both streets, the more important first; one in each town.
        assertEquals(listOf(3, 4), ids(idx, "herzl"))
        assertEquals(listOf(3), ids(idx, "herzl haifa"))
        assertNull(idx.search("herzl haifa")[0].house)
        assertEquals(listOf(4), ids(idx, "herzl tel aviv"))
        // A number the street hasn't: not found.
        assertEquals(emptyList(), ids(idx, "herzl 99 haifa"))
        assertEquals("12א", idx.search("herzl 12א")[0].house?.number)
    }

    @Test fun namesAreFoundInEveryLanguageAndAsTheyStart() = index().use { idx ->
        assertEquals(listOf(2), ids(idx, "jerusalem"))
        assertEquals(listOf(2), ids(idx, "ירושלים"))
        assertEquals(listOf(2), ids(idx, "ירושלי")) // still typing: the final letter's yet to come
        assertEquals(listOf(1), ids(idx, "tlv")) // another name
        assertEquals(listOf(7), ids(idx, "haari"))
        assertEquals(listOf(7), ids(idx, "ha'ari"))
        assertEquals(listOf(6), ids(idx, "dizengof"))
        assertEquals(emptyList(), ids(idx, "nowhere"))
        // Words across all the blocks of words.
        assertEquals(51, ids(idx, "cafe").size)
        assertEquals(1, ids(idx, "zephyr").size)
        assertEquals(1, ids(idx, "apple").size)
        assertFalse(idx.search("jerusalem")[0].loose)
    }

    @Test fun aWordOneLetterOffIsStillFound() = index().use { idx ->
        for (q in listOf("jerusalm", "jerrusalem", "jerusalen", "jreusalem")) {
            val hits = idx.search(q)
            assertEquals(listOf(2), hits.map { it.entry.id }, q)
            assertTrue(hits[0].loose)
        }
        assertEquals(listOf(6), ids(idx, "dizingoff"))
        // Short words aren't taken loosely; nor a wrong first letter.
        assertEquals(emptyList(), ids(idx, "hrzl"))
        assertEquals(emptyList(), ids(idx, "kerusalem"))
    }

    @Test fun oneOff() {
        assertTrue(SearchIndex.oneOff("summti", "summit"))
        assertTrue(SearchIndex.oneOff("sumit", "summit"))
        assertTrue(SearchIndex.oneOff("summmit", "summit"))
        assertTrue(SearchIndex.oneOff("summat", "summits"))
        assertFalse(SearchIndex.oneOff("smumti", "summit"))
    }

    @Test fun offlineSearchUsesAMapsIndex() {
        val dir = "${tempDir.trimEnd('/', '\\')}/maparound-index-${kotlin.random.Random.nextInt(1_000_000)}"
        val map = "$dir/asia__test.map"
        fileSystem.createDirectories(dir.toPath())
        try {
            // Not a map: only its size is read, for its index's name.
            fileSystem.write(map.toPath()) { writeUtf8("0123456789") }
            fileSystem.write("$dir/asia__test.10.search".toPath()) { write(Base64.decode(WRITTEN)) }
            assertEquals("$dir/asia__test.10.search", SearchIndexFiles.indexFor(map))
            val far = GeoPoint(29.5, 34.9) // Eilat: the whole region is searched
            val house = SearchEngine.offline("Herzl 12 Haifa", far, listOf(map), "en").first()
            assertEquals("Herzl 12", house.name)
            assertEquals("Haifa", house.detail)
            assertEquals(32.8123, house.lat, 1e-6)
            assertEquals(0, house.score)
            val streets = SearchEngine.offline("herzl", GeoPoint(32.06, 34.77), listOf(map), "en")
            assertEquals(listOf("Tel Aviv-Yafo", "Haifa"), streets.map { it.detail.substringAfter(" · ") }) // the nearest first
            val peak = SearchEngine.offline("meron", far, listOf(map), "he").single()
            assertEquals("הר מירון", peak.name)
            assertTrue("1,208" in peak.detail || "1208" in peak.detail, peak.detail)
            val loose = SearchEngine.offline("jerusalm", far, listOf(map), "en").single()
            assertEquals(SearchResult.LOOSE, loose.score)
            // Another build of the map: its index isn't this one's.
            fileSystem.write(map.toPath()) { writeUtf8("01234567890") }
            assertNull(SearchIndexFiles.indexFor(map))
        } finally {
            fileSystem.deleteRecursively(dir.toPath())
        }
    }

    /**
     * Runs with SEARCH_FILE=<a region's .search> (Israel's): prints what some searches find and
     * how long they take, and checks a few.
     */
    @Test fun aRealIndex() {
        val path = app.maparound.shared.testEnv("SEARCH_FILE") ?: return
        SearchIndex.open(path).use { idx ->
            val queries = listOf(
                "herzl 12 haifa", "הרצל 12 חיפה", "ein gedi", "עין גדי", "tel aviv", "dizengof", "masada", "jerusalm",
                "ירושלים", "ha", "רחוב", "kfar", "nahal amud", "נחל עמוד", "eilat", "dizengoff 50 tel aviv",
            )
            for (q in queries) {
                val started = app.maparound.shared.util.nowMillis()
                val hits = idx.search(q)
                val ms = app.maparound.shared.util.nowMillis() - started
                val top = hits.take(4).joinToString(" | ") { h ->
                    idx.name(h.entry).substringBefore('\r') + " (" + h.entry.kind + ")" +
                        (h.house?.let { " #" + it.number } ?: "") + (h.entry.where?.let { " in " + idx.name(idx.entry(it)).substringBefore('\r') } ?: "") +
                        (if (h.loose) " ~" else "")
                }
                println("REAL $q: ${hits.size} hits in $ms ms: $top")
            }
            assertEquals("12", idx.search("herzl 12 haifa").first().house?.number)
            assertTrue(idx.search("jerusalm").any { idx.entry(it.entry.id).kind == "place=city" })
            assertNotNull(idx.search("masada").firstOrNull())
        }
    }

    internal companion object {
        /** Written by my-pipeline's search_index.write: 59 entries, 74 words in 3 blocks. */
        const val WRITTEN =
            "TUFTRUFSQ0gAAQAJTUVUQQAAAHgAAACCS0lORAAAAPoAAABdTkFNRQAAAVcAAAMORU5UUgAABGUAAAScVE9LTgAACQEAAAKHUE9T" +
            "VAAAC4gAAADIRUxFVgAADFAAAAAGU1RSVAAADFYAAAAQTlVNUwAADGYAAAAgeyJkYXRlIjoiMjAyNi0xMi0xNVQwMDowMDowMFoi" +
            "LCJsYW5ndWFnZXMiOlsiaGUiLCJlbiIsImFyIl0sImJib3giOlsyOSwzNCwzNCwzNl0sImVudHJpZXMiOjU5LCJ0b2tlbnMiOjc0" +
            "LCJzdHJlZXRzIjoyLCJudW1iZXJzIjo0fQYKcGxhY2U9Y2l0eRBoaWdod2F5PXRlcnRpYXJ5E2hpZ2h3YXk9cmVzaWRlbnRpYWwM" +
            "bmF0dXJhbD1wZWFrEWhpZ2h3YXk9c2Vjb25kYXJ5DGFtZW5pdHk9Y2FmZR3Xl9eZ16TXlA1lbghIYWlmYQ1hcgjYrdmK2YHYpyvX" +
            "qtecINeQ15HXmdeRLdeZ16TXlQ1lbghUZWwgQXZpdi1ZYWZvDX4IVExWG9eZ16jXldep15zXmdedDWVuCEplcnVzYWxlbRHXlNeo" +
            "16bXnA1lbghIZXJ6bB7XlNeoINee15nXqNeV158NZW4ITW91bnQgTWVyb24b15PXmdeW16DXkteV16MNZW4IRGl6ZW5nb2ZmE9eU" +
            "15DXqCLXmQ1lbghIYSdBcmkKQXBwbGUgQ2FmZQtCcmlkZ2UgQ2FmZQtDYW55b24gQ2FmZQpEZWx0YSBDYWZlCUVjaG8gQ2FmZQtG" +
            "YWxjb24gQ2FmZQtHYXJkZW4gQ2FmZQtIYXJib3IgQ2FmZQtJc2xhbmQgQ2FmZQxKYXNtaW5lIENhZmULS2V0dGxlIENhZmUMTGFu" +
            "dGVybiBDYWZlC01lYWRvdyBDYWZlC05lY3RhciBDYWZlDE9yY2hhcmQgQ2FmZQtQZWJibGUgQ2FmZQtRdWFycnkgQ2FmZQpSaXZl" +
            "ciBDYWZlC1N1bW1pdCBDYWZlC1R1bm5lbCBDYWZlC1VwbGFuZCBDYWZlC1ZhbGxleSBDYWZlC1dpbGxvdyBDYWZlClhlbm9uIENh" +
            "ZmULWWFycm93IENhZmULWmVwaHlyIENhZmUKQW1iZXIgQ2FmZQpCaXJjaCBDYWZlCkNlZGFyIENhZmUJRHVuZSBDYWZlCkVtYmVy" +
            "IENhZmUJRmVybiBDYWZlCkdyb3ZlIENhZmUKSGF6ZWwgQ2FmZQlJcmlzIENhZmUMSnVuaXBlciBDYWZlCUtlbHAgQ2FmZQpMb3R1" +
            "cyBDYWZlCk1hcGxlIENhZmULTmV0dGxlIENhZmUKT2xpdmUgQ2FmZQtQb3BsYXIgQ2FmZQtRdWluY2UgQ2FmZQlSZWVkIENhZmUJ" +
            "U2FnZSBDYWZlClRoeW1lIENhZmUKVW1iZXIgQ2FmZQtWaW9sZXQgQ2FmZQpXaGVhdCBDYWZlCFlldyBDYWZlC1ppbm5pYSBDYWZl" +
            "AAAAAAAAyAAB9GWQAhXjyAAAAAAAAAAeAADHAAHpgIACErNgAAAAAAAAAEoAAMYAAeTFkAIZQxAAAAAAAAAAZgABeAEB9KvgAhX/" +
            "IAAAAAEAAABmAAJuAQHpMmACEoxQAAAAAgAAAHgAA2QCAfeCcAIcUFAAAAAAAAAAlwABWgAB6XiwAhKb8AAAAAIAAACzAARQAAHt" +
            "URACE+vgAAAAAQAAAMcABQoAAehIAAITAYAAAAAAAAAA0gAFCgAB6EvoAhMBgAAAAAEAAADeAAUKAAHoT9ACEwGAAAAAAAAAAOoA" +
            "BQoAAehTuAITAYAAAAABAAAA9QAFCgAB6FegAhMBgAAAAAAAAAD/AAUKAAHoW4gCEwGAAAAAAQAAAQsABQoAAehfcAITAYAAAAAA" +
            "AAABFwAFCgAB6GNYAhMBgAAAAAEAAAEjAAUKAAHoZ0ACEwGAAAAAAAAAAS8ABQoAAehrKAITAYAAAAABAAABPAAFCgAB6G8QAhMB" +
            "gAAAAAAAAAFIAAUKAAHocvgCEwGAAAAAAQAAAVUABQoAAeh24AITAYAAAAAAAAABYQAFCgAB6HrIAhMBgAAAAAEAAAFtAAUKAAHo" +
            "frACEwGAAAAAAAAAAXoABQoAAeiCmAITAYAAAAABAAABhgAFCgAB6IaAAhMBgAAAAAAAAAGSAAUKAAHoimgCEwGAAAAAAQAAAZ0A" +
            "BQoAAeiOUAITAYAAAAAAAAABqQAFCgAB6JI4AhMBgAAAAAEAAAG1AAUKAAHoliACEwGAAAAAAAAAAcEABQoAAeiaCAITAYAAAAAB" +
            "AAABzQAFCgAB6J3wAhMBgAAAAAAAAAHZAAUKAAHoodgCEwGAAAAAAQAAAeQABQoAAeilwAITAYAAAAAAAAAB8AAFCgAB6KmoAhMB" +
            "gAAAAAEAAAH8AAUKAAHorZACEwGAAAAAAAAAAgcABQoAAeixeAITAYAAAAABAAACEgAFCgAB6LVgAhMBgAAAAAAAAAIdAAUKAAHo" +
            "uUgCEwGAAAAAAQAAAicABQoAAei9MAITAYAAAAAAAAACMgAFCgAB6MEYAhMBgAAAAAEAAAI8AAUKAAHoxQACEwGAAAAAAAAAAkcA" +
            "BQoAAejI6AITAYAAAAABAAACUgAFCgAB6MzQAhMBgAAAAAAAAAJcAAUKAAHo0LgCEwGAAAAAAQAAAmkABQoAAejUoAITAYAAAAAA" +
            "AAACcwAFCgAB6NiIAhMBgAAAAAEAAAJ+AAUKAAHo3HACEwGAAAAAAAAAAokABQoAAejgWAITAYAAAAABAAAClQAFCgAB6ORAAhMB" +
            "gAAAAAAAAAKgAAUKAAHo6CgCEwGAAAAAAQAAAqwABQoAAejsEAITAYAAAAAAAAACuAAFCgAB6O/4AhMBgAAAAAEAAALCAAUKAAHo" +
            "8+ACEwGAAAAAAAAAAswABQoAAej3yAITAYAAAAABAAAC1wAFCgAB6PuwAhMBgAAAAAAAAALiAAUKAAHo/5gCEwGAAAAAAQAAAu4A" +
            "BQoAAekDgAITAYAAAAAAAAAC+QAFCgAB6QdoAhMBgAAAAAEAAAMCAAUKAAHpC1ACEwGAAAAAAAAAAEoAAAADAAAAAAAAAPYAAAIG" +
            "AAVhbWJlcgABBHBwbGUCAQN2aXYEAAViaXJjaAYBBXJpZGdlCAAEY2FmZQoCBG55b24+AQRlZGFyQAAFZGVsdGFCAQhpemVuZ29m" +
            "ZkQBA3VuZUYABGVjaG9IAQRtYmVySgAGZmFsY29uTAEDZXJuTgAGZ2FyZGVuUAEEcm92ZVIABWhhYXJpVAIDaWZhVgIEcmJvclgC" +
            "A3plbFoBBGVyemxcAARpcmlzXwEFc2xhbmRhAAdqYXNtaW5lYwEIZXJ1c2FsZW1lAQZ1bmlwZXJnAARrZWxwaQIEdHRsZWsAB2xh" +
            "bnRlcm5tAQRvdHVzbwAFbWFwbGVxAAZtZWFkb3dzAgNyb251AQRvdW50dwAGbmVjdGFyeQIEdHRsZXsABW9saXZlfQEGcmNoYXJk" +
            "fwAGcGViYmxlgQEBBW9wbGFygwEABnF1YXJyeYUBAgRpbmNlhwEABHJlZWSJAQEEaXZlcosBAARzYWdljQEBBXVtbWl0jwEAA3Rl" +
            "bJEBAQRoeW1lkwEBAmx2lQEBBXVubmVslwEABXVtYmVymQEBBXBsYW5kmwEABnZhbGxleZ0BAQVpb2xldJ8BAAV3aGVhdKEBAQVp" +
            "bGxvd6MBAAV4ZW5vbqUBAAR5YWZvpwECBHJyb3epAQECZXerAQAGemVwaHlyrQEBBWlubmlhrwEACNeQ15HXmdeRsQEADteT15nX" +
            "lteg15LXldekswEBB5TXkNeo15m1AQMBqLcBBATXptecuQEBB5fXmdek15S8AQEFmdek15W+AQMLqNeV16nXnNeZ157AAQEJnteZ" +
            "16jXldegwgEBA6rXnMQBAAjYrdmK2YHYp8YBASIBCAEBASMBCTMIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA" +
            "AAAAAAAAAAAAAAAAAAABCgEkAQsBBgElAQwBJgENAScBDgEoAQcBAAEPASkCAwABKgEQAREBAgErASwBEgETAS0BLgEUAQUBBQEV" +
            "AS8BMAEWARcBMQEYATIBMwEZATQBGgEBATUBAQEbATYBHAEdATcBOAEeAR8BAQEgATkBIQE6AQEBBgEHAQUCAwABAAEBAQIBBQEB" +
            "AQAAAAAFBLgAAAADAAAAAAAAAAQAAAAYAwIxMMgByAECMTKQA6AGBDEy15DIAcgBAQIxMsgBkAM="
    }
}
