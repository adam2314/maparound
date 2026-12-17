package app.maparound.tracks

import app.maparound.routing.GeoPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** A recording's points: added to one at a time without copying them all, each a list of its own. */
class PointListTest {
    private fun p(i: Int) = GeoPoint(30.0 + i * 1e-5, 35.0)

    @Test
    fun pointsAddedOneAtATimeAreTheSameList() {
        val plain = ArrayList<GeoPoint>()
        var list = PointList.of(emptyList())
        val views = ArrayList<PointList>()
        // Across several chunks, and a chunk's edges.
        repeat(3 * PointList.CHUNK + 7) { i ->
            plain += p(i)
            val next = list + p(i)
            assertNotSame(list, next) // the map tells changes apart by identity
            list = next
            views += list
        }
        assertEquals<List<GeoPoint>>(plain, list)
        assertEquals(plain.size, list.size)
        // An earlier list stays as it was.
        assertEquals<List<GeoPoint>>(plain.subList(0, PointList.CHUNK), views[PointList.CHUNK - 1])
        assertEquals<List<GeoPoint>>(plain.subList(0, 11), views[10])
        assertFailsWith<IndexOutOfBoundsException> { list[list.size] }
    }

    @Test
    fun aRestoredRecordingGoesOn() {
        for (n in listOf(0, 1, PointList.CHUNK - 1, PointList.CHUNK, PointList.CHUNK + 1, 2 * PointList.CHUNK)) {
            val restored = List(n) { p(it) }
            val more = PointList.of(restored) + p(n) + p(n + 1)
            assertEquals<List<GeoPoint>>(restored + p(n) + p(n + 1), more, "from $n")
        }
        val made = PointList.of(listOf(p(0)))
        assertSame(made, PointList.of(made))
    }

    @Test
    fun theRecorderAddsToIt() {
        TrackRecorder.begin(0L, listOf(p(0), p(1)))
        try {
            repeat(300) { TrackRecorder.append(p(2 + it), 5f) }
            assertEquals(List(302) { p(it) }, TrackRecorder.state.value.points)
        } finally {
            TrackRecorder.end()
        }
    }
}
