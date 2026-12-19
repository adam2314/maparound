package app.maparound.shared

import app.maparound.shared.util.Caches
import kotlin.test.Test
import kotlin.test.assertEquals

class CachesTest {
    @Test
    fun everyCacheAddedIsDroppedUntilItLeaves() {
        var a = 0
        var b = 0
        val stopA = Caches.add { a++ }
        val stopB = Caches.add { b++ }
        try {
            Caches.dropAll()
            assertEquals(1 to 1, a to b)
            stopA()
            Caches.dropAll()
            assertEquals(1 to 2, a to b)
        } finally {
            stopA()
            stopB()
        }
    }

    @Test
    fun oneThatFailsDoesNotStopTheOthers() {
        var dropped = false
        val stopA = Caches.add { error("can't") }
        val stopB = Caches.add { dropped = true }
        try {
            Caches.dropAll()
            assertEquals(true, dropped)
        } finally {
            stopA()
            stopB()
        }
    }
}
