package app.maparound.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals

/** A chart label's room ([labelRoom]): never less than none, which crashed the app's charts. */
class LabelRoomTest {
    @Test
    fun toTheCanvasFarEdges() {
        val room = labelRoom(Size(300f, 330f), Offset(12f, 40.5f))
        assertEquals(288, room.maxWidth)
        assertEquals(290, room.maxHeight) // up, as Compose's own
        assertEquals(0, room.minWidth)
        assertEquals(0, room.minHeight)
    }

    @Test
    fun noneBelowOrBesideASqueezedChart() {
        // An elevation profile squeezed to nothing: its top label 1 dp (3 px) down was -3 px of room.
        val flat = labelRoom(Size(300f, 0f), Offset(12f, 3f))
        assertEquals(0, flat.maxHeight)
        assertEquals(288, flat.maxWidth)
        val narrow = labelRoom(Size(8f, 100f), Offset(12f, 6f))
        assertEquals(0, narrow.maxWidth)
        assertEquals(94, narrow.maxHeight)
    }

    @Test
    fun aboveTheTopHasMore() {
        // The lowest height's label 15 dp above its line, on a short chart: it starts above the canvas.
        assertEquals(70, labelRoom(Size(300f, 40f), Offset(12f, -30f)).maxHeight)
    }
}
