package app.maparound.tracks

import app.maparound.routing.GeoPoint
import app.maparound.routing.TrackStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live state of the GPS recorder, observed by the map and the Routes screen. The platform's
 * recorder (Android: RecordingService) feeds it with [begin], [append], [accuracy] and [end].
 */
object TrackRecorder {
    data class State(
        val recording: Boolean = false,
        val points: List<GeoPoint> = emptyList(),
        val startedAt: Long? = null,
        val stats: TrackStats = TrackStats.EMPTY,
        /** Latest fix accuracy in metres, for the "waiting for GPS" hint. */
        val accuracyM: Float? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** The stats so far, added to point by point: a long recording isn't gone over at every fix. */
    private var stats = TrackStats.Adder()

    fun begin(startedAt: Long, restored: List<GeoPoint>) {
        stats = TrackStats.Adder().apply { restored.forEach(::add) }
        _state.value = State(recording = true, points = restored, startedAt = startedAt, stats = stats.stats)
    }

    fun append(p: GeoPoint, accuracy: Float?) {
        val s = _state.value
        stats.add(p)
        _state.value = s.copy(points = PointList.of(s.points) + p, stats = stats.stats, accuracyM = accuracy)
    }

    fun accuracy(accuracy: Float?) {
        _state.value = _state.value.copy(accuracyM = accuracy)
    }

    fun end(): State {
        val s = _state.value
        _state.value = State()
        return s
    }
}

/**
 * A recording's points, added to at every fix: in chunks of [CHUNK] that don't change once full,
 * and the last few, so a point added copies at most those few, not all of them (36,000 after ten
 * hours; docs/PERFORMANCE_PLAN.md). Each is a new list, as the map tells changes apart by identity
 * (LiveMapFeed), and an earlier one stays as it was; nothing in one changes once it's made, so any
 * thread may read it.
 */
internal class PointList private constructor(
    private val full: List<Array<GeoPoint>>,
    private val last: Array<GeoPoint>,
) : AbstractList<GeoPoint>() {
    override val size: Int = full.size * CHUNK + last.size

    override fun get(index: Int): GeoPoint {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("$index of $size")
        val c = index / CHUNK
        return if (c < full.size) full[c][index % CHUNK] else last[index - full.size * CHUNK]
    }

    /** These points and [p]. */
    operator fun plus(p: GeoPoint): PointList =
        if (last.size + 1 == CHUNK) PointList(full + arrayOf(arrayOf(*last, p)), emptyArray()) else PointList(full, arrayOf(*last, p))

    companion object {
        const val CHUNK = 256

        /** [points] as a [PointList] (a recording restored, or just begun): copied once. */
        fun of(points: List<GeoPoint>): PointList {
            if (points is PointList) return points
            val chunks = points.chunked(CHUNK).map { it.toTypedArray() }
            return if (chunks.isNotEmpty() && chunks.last().size < CHUNK) PointList(chunks.dropLast(1), chunks.last()) else PointList(chunks, emptyArray())
        }
    }
}
