package app.maparound.shared

import okio.Path

// zlib, which Okio has on Android and iOS but not in the browser.

/** [data] as a zlib stream (as in PNG's IDAT chunk). */
expect fun zlibDeflate(data: ByteArray): ByteArray

/**
 * The zlib stream [data] unpacked (a PNG's IDAT chunks, joined). Android and iOS only: the
 * browser draws the pictures that need it itself (the weather maps: weather.js).
 */
expect fun zlibInflate(data: ByteArray): ByteArray

/** Unpacks the gzip file [gz] into [out] (on [fileSystem]). */
expect fun gunzipFile(gz: Path, out: Path)

/** The gzip file [data] unpacked, in memory (the browser: its own DecompressionStream). */
expect suspend fun gunzip(data: ByteArray): ByteArray
