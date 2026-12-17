package app.maparound.routing

import app.maparound.i18n.T

// Plain Kotlin: the lanes before a turn, from the maps' turn:lanes. Unit-tested.

/**
 * The lanes of the road before a turn, left to right as the driver sees them, each with its
 * arrows (OSM's turn:lanes values: "left", "through", "slight_right", "none" for an unmarked one)
 * and whether it's one for the turn ([Lane.take]).
 */
data class Lanes(val lanes: List<Lane>) {
    data class Lane(val directions: List<String>, val take: Boolean)

    /** Worth showing: two lanes or more, some for the turn and some not. */
    val useful: Boolean
        get() = lanes.size >= 2 && lanes.any { it.take } && lanes.any { !it.take }
}

/** Which lanes a turn wants, and how that's said. docs/NAVIGATION_SEARCH_PLAN.md, step 5. */
object LaneGuide {
    /** turn:lanes's value as lanes of arrows: "left|through;right|" → [[left], [through, right], [none]]. */
    fun parse(value: String): List<List<String>> =
        value.split('|').map { lane -> lane.split(';').map { it.trim().lowercase().ifEmpty { NONE } } }

    /**
     * The lanes of turn:lanes [value] for [turn]: the lanes with its arrows marked, trying the
     * nearest arrows when none has its own (a left turn from a lane marked "slight_left"). Null
     * when there's nothing to say: fewer than two lanes, a turn lanes don't help with (a
     * roundabout, a stop), or no lane fits it.
     */
    fun forTurn(value: String?, turn: Turn): Lanes? {
        val lanes = parse(value?.takeIf { it.isNotBlank() } ?: return null)
        if (lanes.size < 2) return null
        for (arrows in WANTED[turn] ?: return null) {
            val take = lanes.map { l -> l.any { it in arrows } }
            if (take.any { it }) return Lanes(lanes.mapIndexed { i, d -> Lanes.Lane(d, take[i]) })
        }
        return null
    }

    /**
     * What to say: "use the right two lanes", when the lanes for the turn are all at one side of
     * the road and not all of it; null otherwise (they're in the middle, or every lane will do).
     */
    fun said(l: Lanes?): String? {
        if (l == null || !l.useful) return null
        val take = l.lanes.map { it.take }
        val n = take.count { it }
        val left = take.take(n).all { it }
        val right = take.takeLast(n).all { it }
        return when {
            left && !right -> T.nav.useLanes(left = true, n)
            right && !left -> T.nav.useLanes(left = false, n)
            else -> null
        }
    }

    /** The arrow drawn for a lane's [direction] (the turn it shows). */
    fun turnOf(direction: String): Turn = when (direction) {
        "left" -> Turn.LEFT
        "sharp_left" -> Turn.SHARP_LEFT
        "slight_left", "merge_to_left" -> Turn.SLIGHT_LEFT
        "right" -> Turn.RIGHT
        "sharp_right" -> Turn.SHARP_RIGHT
        "slight_right", "merge_to_right" -> Turn.SLIGHT_RIGHT
        "reverse" -> Turn.U_TURN_LEFT
        else -> Turn.STRAIGHT
    }

    const val NONE = "none"

    /** For each turn, the arrows that fit it, the best first. */
    private val WANTED: Map<Turn, List<Set<String>>> = mapOf(
        Turn.STRAIGHT to listOf(setOf("through", NONE)),
        Turn.LEFT to listOf(setOf("left"), setOf("sharp_left", "slight_left")),
        Turn.SHARP_LEFT to listOf(setOf("sharp_left"), setOf("left")),
        Turn.SLIGHT_LEFT to listOf(setOf("slight_left"), setOf("left"), setOf("merge_to_left")),
        Turn.KEEP_LEFT to listOf(setOf("slight_left"), setOf("left")),
        Turn.EXIT_LEFT to listOf(setOf("slight_left"), setOf("left"), setOf("merge_to_left")),
        Turn.RIGHT to listOf(setOf("right"), setOf("sharp_right", "slight_right")),
        Turn.SHARP_RIGHT to listOf(setOf("sharp_right"), setOf("right")),
        Turn.SLIGHT_RIGHT to listOf(setOf("slight_right"), setOf("right"), setOf("merge_to_right")),
        Turn.KEEP_RIGHT to listOf(setOf("slight_right"), setOf("right")),
        Turn.EXIT_RIGHT to listOf(setOf("slight_right"), setOf("right"), setOf("merge_to_right")),
        Turn.U_TURN_LEFT to listOf(setOf("reverse")),
        Turn.U_TURN_RIGHT to listOf(setOf("reverse")),
    )
}
