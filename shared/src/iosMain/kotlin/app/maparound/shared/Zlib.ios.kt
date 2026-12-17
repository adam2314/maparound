package app.maparound.shared

import okio.Buffer
import okio.Deflater
import okio.DeflaterSink
import okio.GzipSource
import okio.Inflater
import okio.InflaterSource
import okio.Path
import okio.buffer
import okio.use

actual fun zlibDeflate(data: ByteArray): ByteArray {
    val out = Buffer()
    DeflaterSink(out, Deflater()).use { it.write(Buffer().write(data), data.size.toLong()) }
    return out.readByteArray()
}

actual fun zlibInflate(data: ByteArray): ByteArray =
    InflaterSource(Buffer().write(data), Inflater()).buffer().use { it.readByteArray() }

actual fun gunzipFile(gz: Path, out: Path) {
    GzipSource(fileSystem.source(gz)).buffer().use { input -> fileSystem.write(out) { writeAll(input) } }
}

actual suspend fun gunzip(data: ByteArray): ByteArray =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { GzipSource(Buffer().write(data)).buffer().use { it.readByteArray() } }
