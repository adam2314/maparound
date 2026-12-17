package app.maparound.shared

import app.maparound.shared.mapsforge.MapsforgeFile
import app.maparound.shared.mvt.MapsforgeToMvt
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlin.math.cos

/**
 * Measures building vector tiles from a real map (MAP_FILE): time and bytes per zoom, over the
 * whole map or over TILE_BOX ("south,west,north,east", a city's middle).
 */
class TileCostTest {
    @Test
    fun cost() {
        val path = System.getenv("MAP_FILE")
        assumeTrue(path != null && File(path).isFile)
        val m = MapsforgeFile(openTestFile(path!!))
        val h = m.header
        val box = System.getenv("TILE_BOX")?.split(',')?.map { it.trim().toDouble() }?.takeIf { it.size == 4 }
        val (south, west, north, east) = box ?: listOf(h.minLat, h.minLon, h.maxLat, h.maxLon)
        for (z in 12..16) {
            val x0 = lonX(west, z); val x1 = lonX(east, z)
            val y0 = latY(north, z); val y1 = latY(south, z)
            val tiles = ArrayList<Pair<Int, Int>>()
            for (x in x0..x1) for (y in y0..y1) tiles += x to y
            // Warm up, then time.
            for ((x, y) in tiles.take(50)) MapsforgeToMvt.tile(listOf(m), z, x, y)
            var bytes = 0L
            // The tiles' bytes, summed up: the same before and after a change that keeps the output.
            val crc = java.util.zip.CRC32()
            // And what's allocated for them (the garbage the tile workers leave).
            val threads = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
            val a0 = threads.getThreadAllocatedBytes(Thread.currentThread().id)
            val t0 = System.nanoTime()
            for ((x, y) in tiles) MapsforgeToMvt.tile(listOf(m), z, x, y).let { bytes += it.size; crc.update(it) }
            val ms = (System.nanoTime() - t0) / 1e6
            val allocated = (threads.getThreadAllocatedBytes(Thread.currentThread().id) - a0) / tiles.size / 1024
            println("z$z tiles=${tiles.size} total=${"%.1f".format(ms)} ms per tile=${"%.3f".format(ms / tiles.size)} ms bytes=${bytes / 1024} KB allocated per tile=$allocated KB crc=${crc.value.toString(16)}")
            // MapAround's public transport (my-pipeline: pt lines and pt_stop points), as read.
            var lines = 0
            var stops = 0
            var sample: String? = null
            for ((x, y) in tiles) {
                val d = m.read(z, x, y)
                lines += d.ways.count { w -> w.tags.any { it.key == "pt" } }
                stops += d.pois.count { p -> p.tags.any { it.key == "pt_stop" } }
                if (sample == null) sample = d.pois.firstOrNull { p -> p.tags.any { it.key == "pt_stop" } }?.tags?.joinToString { "${it.key}=${it.value}" }
            }
            if (lines + stops > 0) println("  public transport: $lines line copies, $stops stops; a stop: $sample")
        }
    }

    private fun lonX(lon: Double, z: Int) = floor((lon + 180.0) / 360.0 * (1 shl z)).toInt()
    private fun latY(lat: Double, z: Int): Int {
        val r = lat * PI / 180.0
        return floor((1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * (1 shl z)).toInt()
    }
}

/** Measures what a long recording costs: its line as GeoJSON per fix, and its GPX read at start. */
class RecordingCostTest {
    @Test
    fun cost() {
        assumeTrue(System.getenv("PERF") != null)
        for (n in listOf(3_600, 10_000, 36_000)) {
            val pts = List(n) { i -> app.maparound.routing.GeoPoint(18.3 + i * 1e-5, -81.2 + i * 1.3e-5, 12.0 + i % 50, 1_765_000_000_000L + i * 1000L) }
            repeat(5) { app.maparound.map.maplibre.GeoJson.collection(listOfNotNull(app.maparound.map.maplibre.GeoJson.line(pts, emptyMap()))) }
            var t0 = System.nanoTime()
            var len = 0
            repeat(10) { len = app.maparound.map.maplibre.GeoJson.collection(listOfNotNull(app.maparound.map.maplibre.GeoJson.line(pts, emptyMap()))).length }
            val jsonMs = (System.nanoTime() - t0) / 1e7
            val track = app.maparound.tracks.Track("t", app.maparound.tracks.TrackKind.values().last(), pts, 0L)
            val sb = StringBuilder()
            app.maparound.tracks.Gpx.write(track, sb)
            val bytes = sb.toString().encodeToByteArray()
            repeat(3) { app.maparound.tracks.Gpx.read(bytes, "t", 0L) }
            t0 = System.nanoTime()
            repeat(5) { app.maparound.tracks.Gpx.read(bytes, "t", 0L) }
            val gpxMs = (System.nanoTime() - t0) / 5e6
            val noop = object : app.maparound.shared.util.XmlHandler {}
            t0 = System.nanoTime()
            repeat(5) { app.maparound.shared.util.Xml.parse(bytes, noop) }
            val xmlMs = (System.nanoTime() - t0) / 5e6
            val times = pts.map { "2026-12-13T10:%02d:%02dZ".format((it.time!! / 60000) % 60, (it.time!! / 1000) % 60) }
            repeat(3) { times.forEach { app.maparound.shared.util.parseIsoTime(it) } }
            t0 = System.nanoTime()
            repeat(5) { times.forEach { app.maparound.shared.util.parseIsoTime(it) } }
            val timeMs = (System.nanoTime() - t0) / 5e6
            val nums = pts.flatMap { listOf(it.lat.toString(), it.lon.toString(), it.ele.toString()) }
            repeat(3) { nums.forEach { it.toDoubleOrNull() } }
            t0 = System.nanoTime()
            repeat(5) { nums.forEach { it.toDoubleOrNull() } }
            val orNullMs = (System.nanoTime() - t0) / 5e6
            repeat(3) { nums.forEach { try { it.toDouble() } catch (e: NumberFormatException) { null } } }
            t0 = System.nanoTime()
            repeat(5) { nums.forEach { try { it.toDouble() } catch (e: NumberFormatException) { null } } }
            val plainMs = (System.nanoTime() - t0) / 5e6
            println("  toDoubleOrNull=${"%.1f".format(orNullMs)} ms, toDouble=${"%.1f".format(plainMs)} ms")
            println("  xml only=${"%.1f".format(xmlMs)} ms, times only=${"%.1f".format(timeMs)} ms")
            println("points=$n geojson=${"%.1f".format(jsonMs)} ms (${len / 1024} KB) gpx read=${"%.1f".format(gpxMs)} ms (${bytes.size / 1024} KB)")
        }
    }
}

/** Measures making the map's style from the built-in Topo themes (what the first map frame waits for). */
class StyleCostTest {
    @Test
    fun cost() {
        assumeTrue(System.getenv("PERF") != null)
        for (name in listOf("topo2.xml", "topo.xml")) {
            val f = File("../app/src/main/assets/themes/$name")
            assumeTrue(f.isFile)
            val bytes = f.readBytes()
            fun ms(block: () -> Unit): Double { val t0 = System.nanoTime(); block(); return (System.nanoTime() - t0) / 1e6 }
            // First call (cold, as at the app's start), then warm.
            val xml = app.maparound.shared.util.Xml.decode(bytes)
            val menuCold = ms { app.maparound.map.StyleMenu.parse(xml) }
            val convertCold = ms { app.maparound.map.maplibre.ThemeStyle.convert(xml) }
            val menu = app.maparound.map.StyleMenu.parse(xml)
            val cats = menu?.categories(app.maparound.map.StyleChoice())
            val variantCold = ms { app.maparound.map.maplibre.ThemeStyle.convert(xml, cats) }
            repeat(5) { app.maparound.map.maplibre.ThemeStyle.convert(xml, cats); app.maparound.map.StyleMenu.parse(xml) }
            val menuWarm = ms { app.maparound.map.StyleMenu.parse(xml) }
            val convertWarm = ms { app.maparound.map.maplibre.ThemeStyle.convert(xml) }
            val variantWarm = ms { app.maparound.map.maplibre.ThemeStyle.convert(xml, cats) }
            println("$name menu=${"%.0f".format(menuCold)}/${"%.0f".format(menuWarm)} ms convert=${"%.0f".format(convertCold)}/${"%.0f".format(convertWarm)} ms variant=${"%.0f".format(variantCold)}/${"%.0f".format(variantWarm)} ms (cold/warm) layers=${app.maparound.map.maplibre.ThemeStyle.convert(xml, cats).layers.size}")
        }
    }
}
