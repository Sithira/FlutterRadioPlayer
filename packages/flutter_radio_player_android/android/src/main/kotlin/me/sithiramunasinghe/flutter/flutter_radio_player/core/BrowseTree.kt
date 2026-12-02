package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo

/* A source whose id repeats an earlier one is listed once; a tap on an id plays the first source that has it. */
internal class BrowseTree(
    private val rootTitle: String,
    private val stationsTitle: String,
    private val untitledStation: String,
    private val artworkUri: (RadioSourceInfo) -> Uri?,
) {
    fun root(): MediaItem = folder(ROOT_ID, rootTitle)

    fun item(mediaId: String, sources: List<RadioSourceInfo>): MediaItem? = when {
        mediaId == ROOT_ID -> root()
        mediaId == STATIONS_ID -> folder(STATIONS_ID, stationsTitle)
        else -> sources.firstOrNull { it.id == mediaId }?.let { station(it) }
    }

    fun children(parentId: String, sources: List<RadioSourceInfo>): List<MediaItem>? = when {
        parentId == ROOT_ID -> if (sources.isEmpty()) emptyList() else listOf(folder(STATIONS_ID, stationsTitle))
        parentId == STATIONS_ID -> sources.distinctBy { it.id }.map { station(it) }
        else -> null
    }

    fun indexOf(mediaId: String, sources: List<RadioSourceInfo>): Int? =
        sources.indexOfFirst { it.id == mediaId }.takeIf { it >= 0 }

    /* Local data only: nothing here makes the system fetch artwork over the network. */
    fun resumptionItems(sources: List<RadioSourceInfo>): List<MediaItem> = sources.map { station(it, withArtwork = false) }

    private fun folder(id: String, title: String): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                .build(),
        )
        .build()

    private fun station(source: RadioSourceInfo, withArtwork: Boolean = true): MediaItem = MediaItem.Builder()
        .setMediaId(source.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(source.title?.takeIf { it.isNotEmpty() } ?: untitledStation)
                .setArtworkUri(if (withArtwork) artworkUri(source) else null)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .build(),
        )
        .build()

    companion object {
        const val ROOT_ID = "frp.root"
        const val STATIONS_ID = "frp.stations"
    }
}
