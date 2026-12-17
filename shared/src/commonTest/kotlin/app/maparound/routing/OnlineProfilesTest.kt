package app.maparound.routing

import app.maparound.testing.assertEquals
import app.maparound.testing.assertNull
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class OnlineProfilesTest {
    private val server = "https://brouter.example/brouter"

    @Test
    fun readsTheId() {
        assertEquals("custom_1797534657239", OnlineProfiles.idIn("{\n  \"profileid\": \"custom_1797534657239\"\n}"))
        assertNull(OnlineProfiles.idIn("{\"error\": \"profile error: unknown lookup value\"}"))
        assertEquals("https://brouter.example/brouter/profile", OnlineProfiles.uploadUrl("$server/"))
    }

    @Test
    fun uploadsOnceAndAgainWhenForgotten() = runTest {
        OnlineProfiles.clear()
        val uploads = ArrayList<String>()
        val asked = ArrayList<String>()
        var forgotten = emptySet<String>()
        var next = 1
        val upload: suspend () -> String = { "custom_${next++}".also { uploads += it } }
        val route: suspend (String) -> String = { name ->
            asked += name
            if (name in forgotten) throw RoutingException("no route") else "route by $name"
        }
        // The server's own profiles: by name.
        assertEquals("route by car-vario", OnlineProfiles.routeWith(server, RouteProfile.CAR, upload, route))
        assertEquals(emptyList<String>(), uploads)
        // Ours: uploaded the first time only.
        assertEquals("route by custom_1", OnlineProfiles.routeWith(server, RouteProfile.JEEP, upload, route))
        assertEquals("route by custom_1", OnlineProfiles.routeWith(server, RouteProfile.JEEP, upload, route))
        assertEquals(listOf("custom_1"), uploads)
        // Forgotten by the server: uploaded again, once.
        forgotten = setOf("custom_1")
        assertEquals("route by custom_2", OnlineProfiles.routeWith(server, RouteProfile.JEEP, upload, route))
        assertEquals(listOf("custom_1", "custom_2"), uploads)
        assertEquals(listOf("car-vario", "custom_1", "custom_1", "custom_1", "custom_2"), asked)
        OnlineProfiles.clear()
    }
}
