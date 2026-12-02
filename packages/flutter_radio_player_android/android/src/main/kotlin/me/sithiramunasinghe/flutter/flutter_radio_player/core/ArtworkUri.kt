package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.Context
import android.net.Uri

internal object ArtworkUri {
    private const val SEGMENT = "a"
    private val TOKEN = Regex("[0-9a-f]{${ArtworkRegistry.TOKEN_BYTES * 2}}")

    fun authority(context: Context): String = "${context.packageName}.flutter_radio_player.artwork"

    fun build(context: Context, token: String): Uri =
        Uri.Builder().scheme("content").authority(authority(context)).appendPath(SEGMENT).appendPath(token).build()

    fun token(uri: Uri): String? {
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != SEGMENT) return null
        return segments[1].takeIf(TOKEN::matches)
    }
}
