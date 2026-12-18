package com.adultaristocrat.cinema

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** Скачивание библиотеки на ПК: обычные файлы, докачка через «.part» */
class DesktopFileStore : LocalFileStore {
    override fun join(vararg parts: String): String =
        parts.filter { it.isNotEmpty() }.drop(1).fold(File(parts.first { it.isNotEmpty() })) { f, p -> File(f, p) }.path

    override fun size(path: String): Long = File(path).let { if (it.isFile) it.length() else -1L }

    override fun writeText(path: String, text: String) {
        val f = File(path)
        f.parentFile?.mkdirs()
        f.writeText(text, Charsets.UTF_8)
    }

    /**
     * Скачивание в несколько потоков с докачкой.
     * «файл.part» сразу занимает полный размер, а «файл.part.map» помнит, какие куски уже записаны, —
     * поэтому после паузы, обрыва или перезапуска качается только недостающее.
     */
    override suspend fun download(url: String, path: String, onProgress: (done: Long, total: Long) -> Unit) {
        withContext(Dispatchers.IO) {
            val target = File(path)
            target.parentFile?.mkdirs()
            val part = File(target.path + ".part")
            val map = File(target.path + ".part.map")
            val info = probe(url)
            if (info.total < MIN_PARALLEL) {
                // Маленький файл или сервер не умеет отдавать куски — один поток
                if (map.exists()) {
                    part.delete()
                    map.delete()
                }
                downloadSingle(url, part, onProgress)
            } else {
                downloadChunks(url, part, map, info, onProgress)
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            map.delete()
            Unit
        }
    }

    private class RemoteFile(val total: Long, val tag: String)

    /** Размер файла, если сервер умеет отдавать его кусками; иначе -1 */
    private fun probe(url: String): RemoteFile {
        val conn = connect(url, "bytes=0-0")
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusError(code)
            if (code != 206) return RemoteFile(-1, "")
            conn.inputStream.use { it.read() }
            val total = conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
            return RemoteFile(total, conn.getHeaderField("ETag").orEmpty().replace(Regex("\\s"), ""))
        } finally {
            conn.disconnect()
        }
    }

    private fun connect(url: String, range: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            if (range != null) setRequestProperty("Range", range)
        }

    private suspend fun downloadChunks(
        url: String, part: File, map: File, info: RemoteFile, onProgress: (Long, Long) -> Unit,
    ) {
        val total = info.total
        val count = ((total + CHUNK - 1) / CHUNK).toInt()
        fun length(i: Int): Long = minOf(CHUNK, total - i * CHUNK)
        val header = "$total;$CHUNK;${info.tag}"
        val ready = BooleanArray(count)
        val saved = map.takeIf { it.isFile }?.readLines()
        if (saved != null) {
            if (saved.getOrNull(0) == header && part.length() == total) {
                saved.getOrNull(1)?.forEachIndexed { i, c -> if (i < count && c == '1') ready[i] = true }
            }
        } else if (part.isFile) {
            // Недокачано прежней версией: файл записан подряд с начала
            for (i in 0 until (part.length() / CHUNK).toInt().coerceAtMost(count)) ready[i] = true
        }
        val lock = Any()
        fun save() {
            // Через временный файл: обрыв питания не испортит карту
            val tmp = File(map.path + ".tmp")
            tmp.writeText(header + "\n" + String(CharArray(count) { if (ready[it]) '1' else '0' }))
            if (!tmp.renameTo(map)) {
                map.delete()
                tmp.renameTo(map)
            }
        }
        save()
        val todo = ArrayDeque((0 until count).filter { !ready[it] })
        val bytes = AtomicLong(ready.indices.filter { ready[it] }.sumOf { length(it) })
        val lastReport = AtomicLong(0)
        RandomAccessFile(part, "rw").use { raf ->
            raf.setLength(total)
            val out = raf.channel
            coroutineScope {
                repeat(minOf(THREADS, todo.size)) {
                    launch {
                        val buf = ByteArray(256 shl 10)
                        while (true) {
                            val i = synchronized(lock) { todo.removeFirstOrNull() } ?: break
                            val from = i * CHUNK
                            val len = length(i)
                            var got = 0L
                            val conn = connect(url, "bytes=$from-${from + len - 1}")
                            try {
                                val code = conn.responseCode
                                if (code !in 200..299) throw HttpStatusError(code)
                                if (code != 206) throw IOException("сервер не отдал кусок файла")
                                conn.inputStream.use { inp ->
                                    while (got < len) {
                                        ensureActive()
                                        val n = inp.read(buf, 0, minOf(buf.size.toLong(), len - got).toInt())
                                        if (n < 0) throw IOException("обрыв связи")
                                        val bb = ByteBuffer.wrap(buf, 0, n)
                                        var at = from + got
                                        while (bb.hasRemaining()) at += out.write(bb, at)
                                        got += n
                                        val now = bytes.addAndGet(n.toLong())
                                        val t = System.currentTimeMillis()
                                        val prev = lastReport.get()
                                        if (t - prev > 300 && lastReport.compareAndSet(prev, t)) {
                                            withContext(Dispatchers.Main) { onProgress(now, total) }
                                        }
                                    }
                                }
                            } finally {
                                conn.disconnect()
                            }
                            synchronized(lock) {
                                out.force(false)
                                ready[i] = true
                                save()
                            }
                        }
                    }
                }
            }
        }
        withContext(Dispatchers.Main) { onProgress(total, total) }
    }

    private suspend fun downloadSingle(url: String, part: File, onProgress: (Long, Long) -> Unit) {
        var have = if (part.isFile) part.length() else 0L
        var conn = connect(url, if (have > 0) "bytes=$have-" else null)
        try {
            if (conn.responseCode == 416) { // уже скачан весь или файл на сервере стал другим — заново
                conn.disconnect()
                have = 0
                conn = connect(url, null)
            }
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusError(code)
            if (code == 200) have = 0 // сервер не умеет докачку — сначала
            val len = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val total = if (len >= 0) have + len else -1L
            RandomAccessFile(part, "rw").use { out ->
                out.setLength(have)
                out.seek(have)
                conn.inputStream.use { inp ->
                    val buf = ByteArray(1 shl 20)
                    var done = have
                    var tick = 0
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (++tick % 8 == 0) {
                            coroutineContext.ensureActive()
                            withContext(Dispatchers.Main) { onProgress(done, total) }
                        }
                    }
                    if (total >= 0 && done < total) throw IOException("обрыв связи")
                    withContext(Dispatchers.Main) { onProgress(done, total) }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        // Часть видео сервер может перекодировать долго (особенно первую после перемотки)
        readTimeout = 180_000
        instanceFollowRedirects = true
    }

    override suspend fun getText(url: String): String = String(getBytes(url), Charsets.UTF_8)

    override suspend fun getBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val conn = open(url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusError(code)
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    override fun append(path: String, bytes: ByteArray) {
        val f = File(path)
        f.parentFile?.mkdirs()
        java.io.FileOutputStream(f, true).use { it.write(bytes) }
    }

    override fun truncate(path: String, size: Long) {
        val f = File(path)
        f.parentFile?.mkdirs()
        RandomAccessFile(f, "rw").use { it.setLength(size.coerceAtLeast(0)) }
    }

    override fun readText(path: String): String? = File(path).takeIf { it.isFile }?.readText(Charsets.UTF_8)

    override fun delete(path: String) {
        File(path).delete()
    }

    override fun rename(from: String, to: String) {
        val a = File(from)
        val b = File(to)
        if (b.exists()) b.delete()
        if (!a.renameTo(b)) {
            a.copyTo(b, overwrite = true)
            a.delete()
        }
    }

    override fun openFolder(path: String) {
        runCatching { java.awt.Desktop.getDesktop().open(File(path)) }
    }

    private companion object {
        const val CHUNK = 8L * 1024 * 1024
        const val THREADS = 4
        const val MIN_PARALLEL = 32L * 1024 * 1024
    }
}
