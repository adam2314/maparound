package app.maparound.shared

import app.maparound.data.MapAroundMaps
import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mapsforge.MfData
import app.maparound.shared.mapsforge.MfPoi
import app.maparound.shared.mapsforge.MfSelector
import app.maparound.shared.mapsforge.MfTag
import app.maparound.shared.mapsforge.MfWay
import app.maparound.shared.mvt.MapsforgeToMvt
import app.maparound.shared.mvt.MvtTile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Public transport in MapAround's maps: tiles of its own, left out of the map's. */
class TransitTilesTest {
    private val z = 13
    private val x = 4889
    private val y = 3323
    private val north = MapsforgeFile.tileLat(y, z) - 0.001
    private val west = MapsforgeFile.tileLon(x, z) + 0.001
    private val line = doubleArrayOf(north, west, north - 0.01, west + 0.01)

    private val street = MfWay(5, listOf(MfTag("highway", "primary"), MfTag("name", "Herzl")), listOf(line), null, null)
    private val buses = MfWay(5, listOf(MfTag("pt", "bus"), MfTag("pt_ref", "5;18;61"), MfTag("pt_ids", "a;b;c")), listOf(line), null, null)
    private val train = MfWay(5, listOf(MfTag("pt", "train"), MfTag("pt_offset", "l05"), MfTag("pt_colour", "#389d48"), MfTag("pt_ref", "S1"), MfTag("pt_ids", "0")), listOf(line), null, null)
    private val stop = MfPoi(north - 0.002, west + 0.002, 5, listOf(MfTag("pt_stop", "bus"), MfTag("pt_name", "Central"), MfTag("pt_ref", "5;18"), MfTag("pt_ids", "a;b")))
    private val cafe = MfPoi(north - 0.003, west + 0.003, 5, listOf(MfTag("amenity", "cafe"), MfTag("name", "Kafe")))
    private val data = MfData(listOf(stop, cafe), listOf(street, buses, train), false)

    @Test
    fun theMapsTilesLeaveItOut() {
        val tile = MvtTile(z, x, y).also { MapsforgeToMvt.add(it, data) }.encode().decodeToString()
        assertTrue("Herzl" in tile && "Kafe" in tile)
        assertFalse("pt_ids" in tile || "Central" in tile || "5;18;61" in tile)
    }

    @Test
    fun itsOwnTilesHaveOnlyIt() {
        val tile = MvtTile(z, x, y).also { MapsforgeToMvt.addTransit(it, data) }.encode().decodeToString()
        assertTrue(MapsforgeToMvt.TRANSIT_LINES in tile && MapsforgeToMvt.TRANSIT_STOPS in tile)
        assertTrue("Central" in tile && "#389d48" in tile && "l05" in tile)
        // The numbers as shown.
        assertTrue("5 · 18 · 61" in tile && "5 · 18" in tile)
        assertFalse("Herzl" in tile || "Kafe" in tile)
    }

    @Test
    fun aStationsNameShowsOnce() {
        fun stop(lat: Double, mode: String, name: String) =
            MfPoi(lat, west + 0.004, 5, listOf(MfTag("pt_stop", mode), MfTag("pt_name", name)))
        val track1 = stop(north - 0.004, "light_rail", "Arlozorov")
        val track2 = stop(north - 0.0043, "light_rail", "Arlozorov") // the other track, ~35 m away
        val bus = stop(north - 0.0042, "bus", "Arlozorov") // a bus stop of the same name: its own
        val far = stop(north - 0.008, "light_rail", "Arlozorov") // ~450 m away: a station of its own
        val t = MvtTile(z, x, y)
        val named = ArrayList<MfPoi>()
        // Two reads of the same tile (its sub-tiles) share what is named.
        MapsforgeToMvt.addTransit(t, MfData(listOf(track1, bus), emptyList(), false), named)
        MapsforgeToMvt.addTransit(t, MfData(listOf(track2, far), emptyList(), false), named)
        assertEquals(listOf(track1, bus, far), named)
        assertTrue(MapsforgeToMvt.TRANSIT_REPEAT in t.encode().decodeToString())
    }

    @Test
    fun theReaderPicksBeforeReadingThePoints() {
        val road = listOf(MfTag("highway", "primary"))
        val pt = listOf(MfTag("pt", "bus"))
        val stopTags = listOf(MfTag("pt_stop", "bus"))
        assertTrue(MfSelector.BASE.keeps(road, MfSelector.TRANSIT_LINE))
        assertFalse(MfSelector.BASE.keeps(pt, MfSelector.TRANSIT_LINE))
        assertFalse(MfSelector.BASE.keeps(stopTags, MfSelector.TRANSIT_STOP))
        assertTrue(MfSelector.TRANSIT.keeps(pt, MfSelector.TRANSIT_LINE))
        assertTrue(MfSelector.TRANSIT.keeps(stopTags, MfSelector.TRANSIT_STOP))
        assertFalse(MfSelector.TRANSIT.keeps(road, MfSelector.TRANSIT_LINE))
        assertTrue(MfSelector.ALL.keeps(pt, MfSelector.TRANSIT_LINE))
    }

    @Test
    fun theMapsVersion() {
        assertEquals(0, MapAroundMaps.versionIn(null))
        assertEquals(0, MapAroundMaps.versionIn("Map data (c) OpenStreetMap contributors"))
        // The first maps, the marked trails alone.
        assertEquals(1, MapAroundMaps.versionIn("Map data (c) OpenStreetMap contributors, ODbL. MapAround maps: marked trails, cliffs, path and track grades."))
        assertEquals(2, MapAroundMaps.versionIn("Map data (c) OpenStreetMap contributors, ODbL. MapAround maps 2: marked trails, public transport, cliffs, path and track grades."))
        assertTrue(MapAroundMaps.versionIn("MapAround maps 12: …") >= MapAroundMaps.TRANSIT)
    }

    /**
     * A real map of MapAround's with public transport (TRANSIT_MAP=<israel-and-palestine.map>, made
     * by my-pipeline from version 2): Tel Aviv's tiles have it in their own, not in the map's.
     */
    @Test
    fun aRealMap() {
        val path = testEnv("TRANSIT_MAP") ?: return
        val map = MapsforgeFile(openTestFile(path))
        assertTrue(MapAroundMaps.versionIn(map.header.comment) >= MapAroundMaps.TRANSIT)
        var lines = 0
        var stops = 0
        for (zoom in listOf(10, 12, 14)) {
            val tx = MapsforgeFile.lonToTileX(34.78, zoom)
            val ty = MapsforgeFile.latToTileY(32.08, zoom)
            val base = MapsforgeToMvt.tile(listOf(map), zoom, tx, ty).decodeToString()
            assertFalse("pt_ids" in base, "z$zoom")
            val t = MvtTile(zoom, tx, ty)
            MapsforgeToMvt.fill(t, listOf(map), zoom, tx, ty, transit = true)
            val transit = t.encode().decodeToString()
            if (MapsforgeToMvt.TRANSIT_LINES in transit) lines++
            if (MapsforgeToMvt.TRANSIT_STOPS in transit) stops++
            assertFalse("highway" in transit || "building" in transit, "z$zoom")
        }
        assertEquals(3, lines)
        assertTrue(stops >= 2)
    }
}
