package app.maparound.shared.util

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Memory the app can give back: kept copies that are made again when needed. Android asks for it
 * when the app goes out of sight (onTrimMemory), and a phone short of memory then has less reason
 * to stop the app while it records, shares or navigates in the background.
 */
object Caches {
    private val lock = SynchronizedObject()
    private var droppers: List<() -> Unit> = emptyList()

    /** [drop] empties a cache; it's called at every [dropAll] until the function returned is called. */
    fun add(drop: () -> Unit): () -> Unit {
        synchronized(lock) { droppers = droppers + drop }
        return { synchronized(lock) { droppers = droppers.filter { it !== drop } } }
    }

    /** Empties every cache, on the main thread; one that fails doesn't stop the others. */
    fun dropAll() {
        for (drop in synchronized(lock) { droppers }) {
            try {
                drop()
            } catch (e: Exception) {
                // Kept, then: it's only memory.
            }
        }
    }
}
