package app.maparound.stats

import app.maparound.shared.fileSystem
import app.maparound.shared.testEnv
import kotlinx.datetime.LocalDate
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AntennasTest {
    /** The register's answer as data.gov.il gives it with records_format=lists (its columns in another order). */
    private val table = """
        {"success":true,"result":{"fields":[
          {"id":"חברה","type":"text"},{"id":"ID","type":"numeric"},{"id":"מס' אתר","type":"text"},
          {"id":"עיר","type":"text"},{"id":"כתובת האתר","type":"text"},{"id":"X_ITM","type":"numeric"},
          {"id":"Y_ITM","type":"numeric"},{"id":"סוג אתר","type":"text"},{"id":"תאריך היתר הפעלה","type":"text"},
          {"id":"תוצאה מירבית ב% ביחס לסף הבריאות","type":"numeric"},{"id":"קובץ הפעלה","type":"text"},
          {"id":"טכנולוגיית שידור","type":"text"}],
         "records":[
          ["פלאפון",6894,"216464","ירושלים","דרך שלווה 2",217831,630534,"אתר זעיר פנימי","23/01/2023",3.77,"http://documents.sviva.gov.il/B002_3_216464_20230123_1204.pdf","דור 3 4"],
          ["PHI (משרת את הוט ופרטנר)",1529,"EA2426A","ארגמן","צפונית ליישוב ארגמן  5 ק\"מ",251991,679775,"תורן קרקעי","30/12/2021",0.11,"","דור  2 3 4 5"],
          ["סלקום",77,"TA100","תל אביב","אבן גבירול 30 תל אביב",180500,664900,"תורן על הגג","",null,null,"דור 4 5"],
          ["סלקום",78,"TA101","תל אביב","אבן גבירול 32",180510,664910,"תורן על הגג","01/01/2020",1.0,null,"לא פעיל"],
          ["סלקום",79,"XX1","?","?",0,0,"תורן קרקעי","01/01/2020",1.0,null,"דור 4"],
          ["גולן",80,"G1","חיפה","",200000,745000,"תורן קרקעי","01/01/2020",1.0,null,"דור 4"]
         ],"total":6}}
    """.trimIndent()

    @Test
    fun theRegistersRows() {
        val sites = Antennas.parse(table)
        // Not transmitting, off the grid, and a company that isn't one of the networks: left out.
        assertEquals(listOf(6894L, 1529L, 77L), sites.map { it.id })
        val jerusalem = sites[0]
        assertEquals(Antennas.Network.PELEPHONE, jerusalem.network)
        assertEquals("216464", jerusalem.number)
        assertTrue(jerusalem.lat in 31.70..31.85 && jerusalem.lon in 35.10..35.30, "${jerusalem.lat},${jerusalem.lon}")
        assertEquals(Antennas.Kind.SMALL_INDOOR, jerusalem.kind)
        assertEquals("אתר זעיר פנימי", jerusalem.kindHe)
        assertEquals(listOf(3, 4), jerusalem.generations)
        assertEquals("4G", jerusalem.newest)
        assertEquals(LocalDate(2023, 1, 23), jerusalem.permitted)
        assertEquals(3.77, jerusalem.radiationPercent)
        assertEquals("http://documents.sviva.gov.il/B002_3_216464_20230123_1204.pdf", jerusalem.permitUrl)
        val argaman = sites[1]
        assertEquals(Antennas.Network.PHI, argaman.network)
        assertEquals("צפונית ליישוב ארגמן 5 ק\"מ", argaman.address)
        assertEquals("5G", argaman.newest)
        assertNull(argaman.permitUrl)
        val telAviv = sites[2]
        assertEquals(Antennas.Network.CELLCOM, telAviv.network)
        assertNull(telAviv.permitted)
        assertNull(telAviv.radiationPercent)
        assertEquals(listOf(1, 1, 1), Antennas.counts(sites).let { listOf(it[0], it[1], it[2]) })
        assertTrue(Antennas.parse("not json").isEmpty())
    }

    @Test
    fun wordsOfTheRegister() {
        assertEquals(listOf(2, 3, 4, 5), Antennas.generations("דור  2 3 4 5"))
        assertEquals(listOf(4), Antennas.generations("דור 4"))
        assertEquals(emptyList(), Antennas.generations("מיקרוגלים"))
        assertEquals(Antennas.Network.CELLCOM, Antennas.network("סלקום"))
        assertEquals(Antennas.Network.PHI, Antennas.network("PHI (משרת את הוט ופרטנר)"))
        assertNull(Antennas.network(null))
        assertEquals(Antennas.Kind.ROOFTOP_POLE, Antennas.kind("אנטנת עוקץ"))
        assertEquals(Antennas.Kind.ON_A_WALL, Antennas.kind("אנטנה משתפלת"))
        assertEquals(Antennas.Kind.WIRELESS_ACCESS, Antennas.kind("מתקן גישה אלחוטי"))
        assertEquals(Antennas.Kind.OTHER, Antennas.kind("רפיטר"))
        assertEquals("רח׳ וייצמן 4", Antennas.words("רח` וייצמן  4"))
        assertEquals("בני עי״ש", Antennas.words("בני עי``ש"))
        assertEquals("תל אביב-יפו", Antennas.words("תל אביב -יפו"))
        assertEquals("פוריה - נווה עובד", Antennas.words("פוריה - נווה עובד"))
        assertEquals(LocalDate(2021, 12, 30), Antennas.date("30/12/2021"))
        assertNull(Antennas.date("31/02/2021"))
        assertNull(Antennas.date("2021-12-30"))
    }

    @Test
    fun onTheMapByNetwork() {
        val sites = Antennas.parse(table)
        val all = Antennas.geoJson(sites, emptySet())
        assertEquals(3, Regex("\"Feature\"").findAll(all).count())
        assertTrue("\"tap\":\"data:a:6894\"" in all && "\"label\":\"5G\"" in all)
        // Pelephone taken off.
        val some = Antennas.geoJson(sites, setOf(Antennas.Network.PELEPHONE.ordinal))
        assertTrue("data:a:6894" !in some && "data:a:1529" in some)
        assertEquals("""{"type":"FeatureCollection","features":[]}""", Antennas.geoJson(emptyList(), emptySet()))
    }

    @Test
    fun askedForOnlyWhatsShown() {
        val url = Antennas.tableUrl("abc")
        assertTrue(url.startsWith("https://data.gov.il/api/3/action/datastore_search?resource_id=abc&"))
        assertTrue("records_format=lists" in url && "fields=ID%2C%D7%97%D7%91%D7%A8%D7%94" in url, url)
    }

    /** The register as data.gov.il gave it (ANTENNAS_JSON=<a saved [Antennas.tableUrl] answer>). */
    @Test
    fun theRealRegister() {
        val path = testEnv("ANTENNAS_JSON") ?: return
        val text = fileSystem.read(path.toPath()) { readUtf8() }
        val sites = Antennas.parse(text)
        println("Cell sites: ${sites.size}, by network ${Antennas.counts(sites)}, 5G ${sites.count { 5 in it.generations }}")
        assertTrue(sites.size > 8_000)
        // In Israel (and the West Bank, the Golan): none misplaced by the grid's conversion.
        val outside = sites.filterNot { it.lat in 29.4..33.4 && it.lon in 34.2..35.95 }
        assertTrue(outside.isEmpty(), outside.take(3).toString())
    }
}
