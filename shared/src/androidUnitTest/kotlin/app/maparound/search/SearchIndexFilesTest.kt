package app.maparound.search

import app.maparound.data.CatalogEntry
import app.maparound.data.CatalogSource
import app.maparound.data.LocalMap
import app.maparound.data.MapAroundMaps
import app.maparound.map.MapRegions
import app.maparound.shared.TransitTilesTest
import app.maparound.shared.fileSystem
import app.maparound.shared.tempDir
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import java.io.File
import java.net.InetSocketAddress
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A map's search index fetched next to it: from the catalog's address (a server here), checked,
 * kept under the map's size, and removed with the map.
 */
@OptIn(ExperimentalEncodingApi::class)
class SearchIndexFilesTest {
    private val dir = "${tempDir.trimEnd('/', '\\')}/maparound-indexes-${kotlin.random.Random.nextInt(1_000_000)}"
    private val mapPath = "$dir/asia__israel-and-palestine.map"
    private lateinit var server: HttpServer
    private val served = Base64.decode(SearchIndexTest.WRITTEN)
    private var asked = 0

    @BeforeTest fun setUp() {
        MapRegions.source = { File("../app/src/main/assets/regions.bin").readBytes() }
        SearchIndexFiles.forgetFailures()
        fileSystem.createDirectories(dir.toPath())
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/israel.search") { x ->
                asked++
                x.sendResponseHeaders(200, served.size.toLong())
                x.responseBody.use { it.write(served) }
            }
            start()
        }
    }

    @AfterTest fun tearDown() {
        server.stop(0)
        fileSystem.deleteRecursively(dir.toPath())
    }

    /** A small map of MapAround's maps of [version] (the transit test's, its version changed). */
    private fun map(version: Int): LocalMap {
        val bytes = Base64.decode(TransitTilesTest.WRITTEN)
        val marker = "${MapAroundMaps.MARKER} 2".encodeToByteArray()
        val at = (0..bytes.size - marker.size).first { i -> marker.indices.all { bytes[i + it] == marker[it] } }
        bytes[at + marker.size - 1] = ('0' + version).code.toByte()
        fileSystem.write(mapPath.toPath()) { write(bytes) }
        assertEquals(version, MapAroundMaps.version(mapPath))
        return LocalMap(mapPath, bytes.size.toLong(), 0)
    }

    private fun catalog(size: Long?, sha256: String?) = object : CatalogSource {
        override suspend fun list(path: String, forceRefresh: Boolean) = listOf(
            CatalogEntry(
                "asia/israel-and-palestine.map", false, null, size, null, url = "https://example.invalid/m.map",
                search = CatalogEntry.SideFile("http://127.0.0.1:${server.address.port}/israel.search", served.size.toLong(), sha256),
            ),
        )

        override fun urlFor(entry: CatalogEntry) = entry.url!!
    }

    private fun exists(path: String) = fileSystem.exists(path.toPath())

    private fun files() = fileSystem.list(dir.toPath()).map { it.name }.sorted()

    @Test fun anIndexComesWithItsMapAndGoesWithIt() = runBlocking {
        val sha = served.toByteString().sha256().hex()
        val m = map(3)
        val index = SearchIndexFiles.pathFor(m)
        assertEquals("$dir/asia__israel-and-palestine.${m.sizeBytes}.search", index)

        // The catalog's map is another build: its index isn't this one's.
        SearchIndexFiles.sync(listOf(m), catalog(m.sizeBytes + 1, sha), fetch = true)
        assertFalse(exists(index))
        // Not now (mobile data, and the maps wait for Wi‑Fi).
        SearchIndexFiles.sync(listOf(m), catalog(m.sizeBytes, sha), fetch = false)
        assertFalse(exists(index))
        assertEquals(0, asked)

        SearchIndexFiles.sync(listOf(m), catalog(m.sizeBytes, sha), fetch = true)
        assertTrue(exists(index))
        assertEquals(served.toList(), fileSystem.read(index.toPath()) { readByteArray() }.toList())
        assertEquals(index, SearchIndexFiles.indexFor(mapPath))
        // There: not fetched again.
        SearchIndexFiles.sync(listOf(m), catalog(m.sizeBytes, sha), fetch = true)
        assertEquals(1, asked)

        // The map deleted: its index too.
        SearchIndexFiles.sync(emptyList(), catalog(m.sizeBytes, sha), fetch = true)
        assertFalse(exists(index))
    }

    @Test fun aWrongFileIsntKept() = runBlocking {
        val m = map(3)
        fileSystem.write("$dir/asia__israel-and-palestine.123.search".toPath()) { writeUtf8("an older build's") }
        SearchIndexFiles.sync(listOf(m), catalog(m.sizeBytes, "00".repeat(32)), fetch = true)
        assertEquals(1, asked)
        // Neither the download nor the older build's index is left.
        assertEquals(listOf("asia__israel-and-palestine.map"), files())
    }

    @Test fun anOlderMapHasNone() = runBlocking {
        val m = map(2)
        SearchIndexFiles.sync(listOf(m), catalog(m.sizeBytes, null), fetch = true)
        assertEquals(0, asked)
        assertEquals(listOf("asia__israel-and-palestine.map"), files())
    }
}
