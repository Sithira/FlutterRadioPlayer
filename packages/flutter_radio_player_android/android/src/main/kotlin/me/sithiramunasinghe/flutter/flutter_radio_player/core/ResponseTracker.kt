package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.ConcurrentHashMap

internal class ResponseTracker {
    private class Response(val declaredLength: Long) {
        @Volatile
        var bytesRead = 0L
    }

    private val latestByUri = ConcurrentHashMap<Uri, Response>()

    fun hasKnownLength(uri: Uri): Boolean = latestByUri[uri]?.declaredLength?.let { it != C.LENGTH_UNSET.toLong() } ?: false

    fun isCompleteKnownLength(uri: Uri): Boolean {
        val response = latestByUri[uri] ?: return false
        return response.declaredLength != C.LENGTH_UNSET.toLong() && response.bytesRead >= response.declaredLength
    }

    fun decorate(upstream: DataSource.Factory): DataSource.Factory =
        DataSource.Factory { Tracking(upstream.createDataSource()) }

    private inner class Tracking(private val upstream: DataSource) : DataSource {
        private var response: Response? = null

        override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

        override fun open(dataSpec: DataSpec): Long {
            val openedLength = upstream.open(dataSpec)
            val isShoutcast = upstream.responseHeaders.keys.any { it.startsWith("icy-", ignoreCase = true) }
            val opened = Response(if (isShoutcast) C.LENGTH_UNSET.toLong() else openedLength)
            response = opened
            latestByUri[dataSpec.uri] = opened
            return openedLength
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = upstream.read(buffer, offset, length)
            if (count > 0) response?.let { it.bytesRead += count }
            return count
        }

        override fun getUri(): Uri? = upstream.uri

        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        override fun close() = upstream.close()
    }
}
