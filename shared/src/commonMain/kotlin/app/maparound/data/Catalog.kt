package app.maparound.data

import app.maparound.i18n.I18n
import app.maparound.i18n.Language
import app.maparound.shared.util.urlDecode
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

// Plain Kotlin (Android and iOS): the mapsforge map catalog and how downloaded maps are named.

/** One row of the remote map catalog: either a folder (continent / country split in regions) or a .map file. */
data class CatalogEntry(
    val path: String,          // relative to the catalog root, e.g. "europe/germany/" or "europe/austria.map"
    val isDirectory: Boolean,
    val sizeLabel: String?,    // as printed by the server, e.g. "528M"
    val sizeBytes: Long?,      // approximate, parsed from sizeLabel
    val modified: Long?,       // epoch millis of last server-side update
    /** Where to download it, when the catalog says; else the catalog's address + [path]. */
    val url: String? = null,
    /** Why MapAround's map can't be downloaded, or null. */
    val unavailable: Unavailable? = null,
    /**
     * The older map from download.mapsforge.org (no built-in trails), offered while MapAround's
     * isn't there ([unavailable]) or when MapAround's list has no such region.
     */
    val basic: Boolean = false,
    /**
     * Its public transport's details (the side file next to MapAround's map, for the lines it has
     * built in), or null: a map without them.
     */
    val transit: SideFile? = null,
    /** Its search index (the side file for offline search, of a format the app reads), or null. */
    val search: SideFile? = null,
) {
    /** A file that goes with a map: where it is, and its size and sha256 (lower-case hex) when known. */
    data class SideFile(val url: String, val size: Long? = null, val sha256: String? = null)

    val name: String get() = path.removeSuffix("/").substringAfterLast('/')
    val title: String get() = MapNames.titleOf(path)

    /** The folder it's in ("europe/germany/"; "" at the top). */
    val folder: String get() = path.removeSuffix("/").substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }

    /** The folders it's in, as titles ("Europe › Germany"); null at the top. */
    val group: String? get() = MapNames.foldersOf(path)
    val localFileName: String get() = MapNames.localFileName(path)

    enum class Unavailable {
        /** Too big for the free build machines: built once there's money for bigger ones. */
        NEEDS_FUNDING,

        /** Its build failed and there's no earlier one. */
        NOT_BUILT,
    }
}

/** Reading the catalog server's directory listings (https://download.mapsforge.org/maps/v5/). */
object Catalog {
    const val BASE_URL = "https://download.mapsforge.org/maps/v5/"

    // Apache autoindex row: <a href="name">..</a></td><td align="right">2026-08-21 15:48  </td><td align="right"> 43M</td>
    private val ROW = Regex(
        """<a href="([^"?/][^"]*)">[^<]*</a>\s*</td>\s*<td[^>]*>\s*(\d{4}-\d{2}-\d{2} \d{2}:\d{2})?\s*</td>\s*<td[^>]*>\s*([\d.]+[KMGT]?|-)\s*</td>""",
    )

    fun parseListing(html: String, path: String): List<CatalogEntry> =
        ROW.findAll(html).mapNotNull { m ->
            val href = runCatching { urlDecode(m.groupValues[1]) }.getOrNull() ?: return@mapNotNull null
            val isDir = href.endsWith("/")
            if (!isDir && !href.endsWith(".map")) return@mapNotNull null
            val sizeLabel = m.groupValues[3].takeIf { it != "-" }
            CatalogEntry(
                path = path + href,
                isDirectory = isDir,
                sizeLabel = sizeLabel,
                sizeBytes = sizeLabel?.let(::parseSize),
                modified = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::parseUtcMinute),
            )
        }.toList()

    /** "2026-08-21 15:48" (UTC) in epoch milliseconds. */
    private fun parseUtcMinute(s: String): Long? =
        runCatching { LocalDateTime.parse(s.replace(' ', 'T')).toInstant(TimeZone.UTC).toEpochMilliseconds() }.getOrNull()

    fun parseSize(label: String): Long? {
        val unit = label.last()
        val multiplier = when (unit) {
            'K' -> 1L shl 10
            'M' -> 1L shl 20
            'G' -> 1L shl 30
            'T' -> 1L shl 40
            else -> 1L
        }
        val number = if (unit.isDigit()) label else label.dropLast(1)
        return number.toDoubleOrNull()?.let { (it * multiplier).toLong() }
    }
}

/**
 * Downloaded maps are stored flat as `<continent>__<country>[__<region>].map`
 * so equal names in different folders (europe/georgia vs. us/georgia) never clash.
 *
 * The names shown are MapAround's: in Hebrew [RegionNamesHe]'s, in English the file's words, or
 * [english]'s. The files keep Geofabrik's and mapsforge.org's names, so maps and updates still match.
 */
object MapNames {
    private const val SEP = "__"
    private val upper = setOf("us", "uk", "usa", "dc", "dach")
    private val lower = setOf("and", "of", "the", "de", "del", "la", "le", "da", "do")

    /** English names other than the file's words, by path. */
    private val english = mapOf("asia/israel-and-palestine" to "Israel")

    fun localFileName(remotePath: String): String =
        remotePath.removeSuffix(".map").split('/').filter { it.isNotEmpty() }.joinToString(SEP) + ".map"

    /** The path a downloaded map's file stands for ("europe__germany__bayern.map": "europe/germany/bayern"). */
    fun pathOf(fileName: String): String = fileName.removeSuffix(".map").replace(SEP, "/")

    /** A downloaded map's name ("europe__germany__bayern.map": "Bayern", in Hebrew "בוואריה"). */
    fun title(fileName: String): String = titleOf(pathOf(fileName))

    /** The folders a downloaded map is in ("Europe › Germany"); null for one that isn't in any. */
    fun region(fileName: String): String? = foldersOf(pathOf(fileName))

    fun isWorld(fileName: String) = fileName.startsWith("world$SEP")

    /** The name of the map or folder at [path] ("europe/germany/bayern", with ".map" or "/" or not) in the app's language, or in English. */
    fun titleOf(path: String, inEnglish: Boolean = false): String {
        val p = known(bare(path))
        if (!inEnglish && I18n.language == Language.HE) RegionNamesHe[p]?.let { return it }
        return english[p] ?: words(p.substringAfterLast('/'))
    }

    /** The names of the folders [path] is in ("Europe › Germany"); null at the top. */
    fun foldersOf(path: String, inEnglish: Boolean = false): String? {
        val parts = bare(path).split('/').filter { it.isNotEmpty() }.dropLast(1)
        return parts.indices.joinToString(" › ") { titleOf(parts.take(it + 1).joinToString("/"), inEnglish) }.ifEmpty { null }
    }

    /** The other names [path] is found by: in English, and its file's words ("Israel and Palestine"). */
    fun otherNames(path: String): List<String> {
        val p = bare(path)
        val shown = titleOf(p)
        return listOf(titleOf(p, inEnglish = true), words(p.substringAfterLast('/'))).filter { it != shown }.distinct()
    }

    private fun bare(path: String) = path.removeSuffix("/").removeSuffix(".map")

    /** A map known only by its last part (a file copied in, "bayern.map"): the region of that name, when only one has it. */
    private fun known(p: String): String = if ('/' in p) p else bySlug[p] ?: p

    private val bySlug: Map<String, String> by lazy {
        RegionNamesHe.paths.groupBy { it.substringAfterLast('/') }.filterValues { it.size == 1 }.mapValues { it.value[0] }
    }

    private fun words(slug: String): String = slug
        .split('-', '_').filter { it.isNotEmpty() }
        .mapIndexed { i, w ->
            when {
                w in upper -> w.uppercase()
                i > 0 && w in lower -> w
                else -> w.replaceFirstChar { it.titlecase() }
            }
        }
        .joinToString(" ")
}
