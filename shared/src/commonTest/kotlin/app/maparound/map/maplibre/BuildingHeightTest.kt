package app.maparound.map.maplibre

import app.maparound.three.Buildings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The car's and the web's 3D buildings (MapStyle.BUILDING_HEIGHT, a MapLibre expression) stand as
 * high as the phone's 3D view's (Buildings.heightOf). Evaluated here as MapLibre does, `to-number`
 * included: a missing value is 0 there, not null (which stood most buildings 0 m high).
 */
class BuildingHeightTest {
    /** A building's properties as the tiles have them: numbers where MapsforgeToMvt reads them as numbers. */
    private fun props(vararg tags: Pair<String, String>): Map<String, Any> =
        tags.associate { (k, v) -> k to (if (k in setOf("height", "building:levels", "roof:levels")) v.toLongOrNull() ?: v.toDoubleOrNull() ?: v else v) }

    private fun height(vararg tags: Pair<String, String>): Double = (eval(MapStyle.BUILDING_HEIGHT, props(*tags)) as Number).toDouble()

    @Test
    fun asThePhones3dView() {
        val cases = listOf(
            listOf("building" to "yes"),
            listOf("building" to "house"),
            listOf("building" to "apartments"),
            listOf("building" to "garage"),
            listOf("building" to "church"),
            listOf("building" to "warehouse"),
            listOf("building" to "yes", "height" to "31.5"),
            listOf("building" to "apartments", "building:levels" to "8"),
            listOf("building" to "house", "building:levels" to "2", "roof:levels" to "1"),
            listOf("building" to "yes", "height" to "1"),
            listOf("building" to "yes", "building:levels" to "300"),
        )
        for (c in cases) {
            assertEquals(Buildings.heightOf(c.toMap()).toDouble(), height(*c.toTypedArray()), 0.001, "$c")
        }
    }

    @Test
    fun noHeightIsNotZero() {
        // The old expression's mistake: coalesce(to-number(get height), …) is 0 without a height.
        assertEquals(12.0, height("building" to "apartments"))
        assertEquals(7.0, height("building" to "yes"))
        assertEquals(25.0, height("building" to "yes", "building:levels" to "8"))
    }

    @Test
    fun heightsThatArentNumbers() {
        // Kept as text in the tiles: by the floors, else the kind.
        assertEquals(10.0, height("building" to "yes", "height" to "tall", "building:levels" to "3"))
        assertEquals(14.0, height("building" to "office", "height" to "12 m"))
        assertEquals(7.0, height("building" to "yes", "building:levels" to "two"))
    }

    // ---- a MapLibre expression evaluator, for the operators the height uses ----

    private fun eval(e: JsonElement, p: Map<String, Any>): Any? {
        if (e is JsonPrimitive) return e.doubleOrNull ?: e.booleanOrNull ?: e.content
        val a = e as JsonArray
        val op = a[0].jsonPrimitive.content
        fun arg(i: Int) = eval(a[i], p)
        fun num(i: Int) = (arg(i) as Number).toDouble()
        return when (op) {
            "get" -> p[a[1].jsonPrimitive.content]
            "has" -> a[1].jsonPrimitive.content in p
            "case" -> {
                var i = 1
                while (i < a.size - 1) {
                    if (arg(i) == true) return arg(i + 1)
                    i += 2
                }
                arg(a.size - 1)
            }
            "match" -> {
                val input = arg(1)
                var i = 2
                while (i < a.size - 1) {
                    val labels = a[i]
                    val hit = if (labels is JsonArray) labels.any { it.jsonPrimitive.content == input } else labels.jsonPrimitive.content == input
                    if (input is String && hit) return arg(i + 1)
                    i += 2
                }
                arg(a.size - 1)
            }
            // MapLibre's: null is 0; else the first that reads as a number; none: an error.
            "to-number" -> {
                for (i in 1 until a.size) {
                    val v = arg(i) ?: return 0.0
                    val n = when (v) {
                        is Number -> v.toDouble()
                        is String -> v.trim().toDoubleOrNull()
                        is Boolean -> if (v) 1.0 else 0.0
                        else -> null
                    }
                    if (n != null) return n
                }
                error("Could not convert to number")
            }
            "+" -> (1 until a.size).sumOf { num(it) }
            "*" -> (1 until a.size).fold(1.0) { acc, i -> acc * num(i) }
            "min" -> (1 until a.size).minOf { num(it) }
            "max" -> (1 until a.size).maxOf { num(it) }
            else -> error("Not in this evaluator: $op")
        }
    }
}
