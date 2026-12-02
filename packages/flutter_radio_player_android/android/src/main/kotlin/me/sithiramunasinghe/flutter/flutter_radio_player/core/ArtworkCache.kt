package me.sithiramunasinghe.flutter.flutter_radio_player.core

import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ArtworkTarget
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/*
 * Source headers are deliberately not sent: they are credentials for the stream host, and the artwork host is a
 * different party. "Image only" rests on the Content-Type header; the bytes are not decoded here.
 */
internal class ArtworkCache(
    private val dir: File,
    private val openAsset: (String) -> InputStream,
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxFileBytes: Long = MAX_FILE_BYTES,
    private val maxCacheBytes: Long = MAX_CACHE_BYTES,
) {
    private val locks = ConcurrentHashMap<String, Any>()
    private val failedAt = ConcurrentHashMap<String, Long>()

    fun fileFor(target: ArtworkTarget): File {
        val key = target.key
        failedAt[key]?.let { if (clock() - it < FAILURE_MEMORY_MS) throw FileNotFoundException("recently failed") }
        synchronized(locks.computeIfAbsent(key) { Any() }) {
            val file = File(dir, hash(key))
            if (file.isFile && file.length() > 0 && clock() - file.lastModified() < MAX_AGE_MS) return file
            try {
                dir.mkdirs()
                val deadline = clock() + TOTAL_TIMEOUT_MS
                when (target) {
                    is ArtworkTarget.Asset -> openAsset(target.path).use { store(it, file, deadline) }
                    is ArtworkTarget.Remote -> download(target.url, file, deadline)
                }
            } catch (e: Exception) {
                failedAt[key] = clock()
                throw FileNotFoundException(e.message ?: "unavailable")
            }
            failedAt.remove(key)
            prune(file)
            return file
        }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
        failedAt.clear()
    }

    private fun download(start: String, destination: File, deadline: Long) {
        var url = URL(start)
        repeat(MAX_REDIRECTS + 1) {
            if (clock() > deadline) throw IOException("too slow")
            val connection = connect(url).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "image/*")
            }
            try {
                val code = connection.responseCode
                if (code in REDIRECT_CODES) {
                    val next = URL(url, connection.getHeaderField("Location") ?: throw IOException("redirect without location"))
                    val scheme = next.protocol.lowercase()
                    if (scheme != "http" && scheme != "https") throw IOException("redirect leaves http")
                    if (url.protocol.equals("https", true) && scheme == "http") throw IOException("redirect downgrades")
                    url = next
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) throw IOException("status $code")
                val type = connection.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                if (!type.startsWith("image/") || type.contains("svg")) throw IOException("not a bitmap image")
                if (connection.contentLengthLong > maxFileBytes) throw IOException("too large")
                connection.inputStream.use { store(it, destination, deadline) }
                return
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun store(input: InputStream, destination: File, deadline: Long) {
        val temporary = File.createTempFile("art", PARTIAL_SUFFIX, dir)
        try {
            val written = temporary.outputStream().use { copyBounded(input, it, deadline) }
            if (written == 0L) throw IOException("empty")
            if (!temporary.renameTo(destination)) throw IOException("cannot publish")
        } finally {
            temporary.delete()
        }
    }

    private fun copyBounded(input: InputStream, output: OutputStream, deadline: Long): Long {
        val buffer = ByteArray(COPY_BUFFER)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return total
            total += read
            if (total > maxFileBytes) throw IOException("too large")
            if (clock() > deadline) throw IOException("too slow")
            output.write(buffer, 0, read)
        }
    }

    private fun prune(keep: File) {
        val now = clock()
        val files = dir.listFiles().orEmpty()
        files.filter { it.name.endsWith(PARTIAL_SUFFIX) && now - it.lastModified() > PARTIAL_MAX_AGE_MS }.forEach { it.delete() }
        var total = 0L
        for (file in files.filter { it.isFile && !it.name.endsWith(PARTIAL_SUFFIX) }.sortedByDescending { it.lastModified() }) {
            total += file.length()
            if (total > maxCacheBytes && file != keep) file.delete()
        }
    }

    private fun hash(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_FILE_BYTES = 2L * 1024 * 1024
        const val MAX_CACHE_BYTES = 16L * 1024 * 1024
        const val MAX_REDIRECTS = 3
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 8_000
        const val TOTAL_TIMEOUT_MS = 20_000L
        const val FAILURE_MEMORY_MS = 30_000L
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
        const val PARTIAL_MAX_AGE_MS = 10L * 60 * 1000
        const val COPY_BUFFER = 8 * 1024
        const val PARTIAL_SUFFIX = ".part"
        val REDIRECT_CODES = intArrayOf(301, 302, 303, 307, 308)
    }
}
