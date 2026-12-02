package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.ComponentCallbacks2
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

internal class ArtworkProvider : ContentProvider() {
    private val cache by lazy {
        val context = context!!
        ArtworkCache(File(context.cacheDir, CACHE_DIR), openAsset = { context.assets.open(it) })
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("read-only")
        val target = ArtworkUri.token(uri)?.let(ArtworkRegistry::resolve) ?: throw FileNotFoundException("unknown artwork")
        return ParcelFileDescriptor.open(cache.fileFor(target), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = if (ArtworkUri.token(uri) != null) "image/*" else null

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = throw UnsupportedOperationException()

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) cache.clear()
    }

    override fun onLowMemory() = cache.clear()

    private companion object {
        const val CACHE_DIR = "frp_artwork"
    }
}
