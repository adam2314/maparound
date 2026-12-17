package app.maparound.routing

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * MapAround's own BRouter profiles (the Jeep's, jeep.brf) on a routing server that doesn't have
 * them, such as brouter.de: uploaded once to its profile service ([uploadUrl]), then asked for by
 * the id it gives back. The server forgets uploaded profiles after a while: a route asked for by
 * an id it no longer knows fails, and the profile is uploaded again, once.
 */
object OnlineProfiles {
    /** Profiles only MapAround has. */
    private val OWN = setOf(RouteProfile.JEEP)

    private val ids = HashMap<String, String>()
    private val lock = Mutex()

    /** Whether [profile] must be uploaded before a server can route with it. */
    fun isOwn(profile: RouteProfile): Boolean = profile in OWN

    /** Where a BRouter server ([server]: its routing address) takes profiles. */
    fun uploadUrl(server: String): String = "${server.trimEnd('/')}/profile"

    /** The id in the profile service's answer (`{"profileid": "custom_…"}`); null: it refused it. */
    fun idIn(answer: String): String? = Regex("\"profileid\"\\s*:\\s*\"([A-Za-z0-9_\\-]+)\"").find(answer)?.groupValues?.get(1)

    /**
     * [route] asked with the profile's name on [server]: its own name, or for one of ours the id
     * [upload] gets for it (uploading it then, or again when the server has forgotten it).
     */
    suspend fun <T> routeWith(server: String, profile: RouteProfile, upload: suspend () -> String, route: suspend (name: String) -> T): T {
        val name = profile.brouterProfile ?: throw IllegalArgumentException("$profile is not routed")
        if (!isOwn(profile)) return route(name)
        val key = "$server|$name"
        val known = lock.withLock { ids[key] }
        if (known != null) {
            try {
                return route(known)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Maybe forgotten: once more with a fresh upload.
                lock.withLock { if (ids[key] == known) ids.remove(key) }
            }
        }
        val id = lock.withLock { ids[key] ?: upload().also { ids[key] = it } }
        return route(id)
    }

    /** Forgets the ids (tests). */
    fun clear() {
        ids.clear()
    }
}
