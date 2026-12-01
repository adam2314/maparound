package app.maparound.stats

import app.maparound.terrain.GeoBounds
import app.maparound.three.ReliefTiles
import app.maparound.tools.Watersheds
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Watersheds from real relief tiles (Terrain Tiles' Terrarium PNGs), as the web app will work
 * them out for a view. Runs only with RELIEF_TILES=<folder of z/x/y.png> holding the views' tiles.
 */
class WatershedReliefRealTest {
    private val dir = System.getenv("RELIEF_TILES")?.let(::File)

    private fun run(name: String, view: GeoBounds, zoom: Double, context: Boolean = true): Watersheds = runBlocking {
        val area = WatershedArea.forView(view, zoom)!!
        val t0 = System.nanoTime()
        var missing = 0
        val load: suspend (app.maparound.three.TileId) -> ShortArray? = { t ->
            val f = File(dir, "${t.z}/${t.x}/${t.y}.png")
            if (!f.exists()) {
                missing++
                null
            } else {
                val img = ImageIO.read(f)
                val px = IntArray(ReliefTiles.SIZE * ReliefTiles.SIZE)
                img.getRGB(0, 0, ReliefTiles.SIZE, ReliefTiles.SIZE, px, 0, ReliefTiles.SIZE)
                ReliefTiles.decode(px, mapbox = false, tile = t)
            }
        }
        if (context) area.context?.let { c ->
            val ends = Watersheds.endsOf(c.grid(load))
            val places = listOf(
                "the sea off Tel Aviv" to app.maparound.routing.GeoPoint(32.0, 34.6),
                "the Dead Sea" to app.maparound.routing.GeoPoint(31.5, 35.45),
                "Beit Guvrin (west)" to app.maparound.routing.GeoPoint(31.6, 34.9),
                "Teqoa (east)" to app.maparound.routing.GeoPoint(31.6, 35.25),
                "the Moab plateau" to app.maparound.routing.GeoPoint(31.7, 35.85),
            )
            println("  context ${c.bounds}: " + places.joinToString { (n, p) -> "$n ${ends.endAt(p)}" })
        }
        // As the web app works it out: the context first (when there is one), then the area.
        val w = if (context) {
            WatershedLayer(fetch = load).work(area)!!
        } else {
            Watersheds.of(area.grid(load), area.streamM2)
        }
        val t1 = System.nanoTime()
        val main = w.divides.filter { it.weight == Watersheds.MAIN }
        println(
            "$name${if (context) "" else " (no context)"}: zoom ${area.zoom}, ${area.tiles.size} tiles " +
                "(+${area.context?.tiles?.size ?: 0} context, $missing missing), streams from ${area.streamM2 / 1e6} km²: ${w.parts.size} parts, " +
                "${w.parts.count { p -> p.outline.firstOrNull()?.any { it.lat in view.minLat..view.maxLat && it.lon in view.minLon..view.maxLon } == true }} in view; " +
                "divides by weight ${(1..4).map { k -> w.divides.count { it.weight == k } }}; all in ${(t1 - t0) / 1_000_000} ms",
        )
        for ((e, end) in w.ends.withIndex()) {
            println("  end $e: ${if (end.water) "water" else "closed"} at ${end.heightM} m, %.3f, %.3f, %.1f km², %d parts"
                .format(end.at.lat, end.at.lon, end.areaM2 / 1e6, w.parts.count { it.end == e }))
        }
        for (band in 0 until 12) {
            val lat = 31.0 + band * 0.1
            val lons = main.flatMap { d -> d.line.filter { it.lat >= lat && it.lat < lat + 0.1 }.map { it.lon } }
            if (lons.isNotEmpty()) println("  %.1f–%.1f° N: main divide at %.3f–%.3f° E".format(lat, lat + 0.1, lons.min(), lons.max()))
        }
        w
    }

    @Test
    fun theJudeanHillsAtZoomTen() {
        assumeTrue(dir != null && File(dir, "10/612/416.png").exists() && File(dir, "7/76/51.png").exists())
        val view = GeoBounds(31.35, 34.8, 31.88, 35.68)
        val alone = run("Judean hills, zoom 10", view, 10.0, context = false)
        val w = run("Judean hills, zoom 10", view, 10.0)
        // The context knows where the western wadis that leave the area go: the main divide
        // goes on south, where on its own it stopped.
        fun southmost(x: Watersheds) = x.divides.filter { it.weight == Watersheds.MAIN }.flatMap { it.line }.minOfOrNull { it.lat } ?: 90.0
        assertTrue(southmost(w) < southmost(alone) - 0.1, "${southmost(w)} vs ${southmost(alone)}")
        // On the ridge west of the Dead Sea; and on the Moab plateau east of it (35.85–35.9° E:
        // the Dead Sea's side and the eastern desert's), but nowhere over its own basin between.
        val main = w.divides.filter { it.weight == Watersheds.MAIN }.flatMap { it.line }.filter { it.lat in 31.3..31.7 }
        assertTrue(main.any { it.lon in 35.0..35.25 })
        for (p in main) assertTrue(p.lon !in 35.3..35.75, "main divide at ${p.lat}, ${p.lon}")
    }

    @Test
    fun fromTheSeaToTheDeadSeaAtZoomNine() {
        assumeTrue(dir != null && File(dir, "9/305/208.png").exists())
        val w = run("coast to Dead Sea, zoom 9", GeoBounds(31.1, 34.3, 32.15, 36.05), 9.0)
        val main = w.divides.filter { it.weight == Watersheds.MAIN }
        assertTrue(main.isNotEmpty())
        // The watershed between the seas, on the ridge through the Hebron hills and Gush Etzion.
        for (p in main.flatMap { it.line }.filter { it.lat in 31.5..31.7 }) {
            assertTrue(p.lon in 35.0..35.25, "main divide at ${p.lat}, ${p.lon}")
        }
    }
}
