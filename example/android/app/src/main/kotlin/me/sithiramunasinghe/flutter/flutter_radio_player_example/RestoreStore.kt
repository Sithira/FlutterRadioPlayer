package me.sithiramunasinghe.flutter.flutter_radio_player_example

import android.content.Context
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer
import org.json.JSONObject
import java.io.File

object RestoreStore {
    private const val FILE_NAME = "radio_player_restore.json"
    private const val FORMAT_VERSION = 1
    private const val FLUTTER_ASSETS = "asset:///flutter_assets/"

    fun directory(context: Context): File = context.filesDir

    fun read(context: Context): RestoredPlayer? {
        val file = File(directory(context), FILE_NAME)
        if (!file.isFile) return null
        return try {
            parse(file.readText())
        } catch (_: Exception) {
            null
        }
    }

    internal fun parse(text: String): RestoredPlayer? {
        val json = JSONObject(text)
        if (json.getInt("version") != FORMAT_VERSION) return null
        val entries = json.getJSONArray("sources")
        val sources = (0 until entries.length()).map { source(entries.getJSONObject(it)) }
        if (sources.isEmpty()) return null
        return RestoredPlayer(sources, json.getInt("currentIndex"))
    }

    private fun source(json: JSONObject): RadioSourceInfo {
        val url = json.getString("url")
        require(url.isNotEmpty())
        return RadioSourceInfo(
            url = url,
            id = json.optString("id").ifEmpty { null },
            title = json.optString("title").ifEmpty { null },
            artwork = json.optString("artwork").ifEmpty { null }?.let(::artworkOf),
        )
    }

    private fun artworkOf(artwork: String): String =
        if (artwork.startsWith("http://") || artwork.startsWith("https://") || artwork.startsWith("asset:///")) {
            artwork
        } else {
            FLUTTER_ASSETS + artwork
        }
}
