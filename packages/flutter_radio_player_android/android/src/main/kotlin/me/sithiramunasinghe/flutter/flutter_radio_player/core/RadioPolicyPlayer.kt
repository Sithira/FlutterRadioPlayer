package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The session's player: ExoPlayer plus the plugin's playback policies.
 *
 * Wrap-around is reported to controllers as `REPEAT_MODE_ALL`, so the notification and
 * lock-screen buttons wrap, while ExoPlayer itself stays on `REPEAT_MODE_OFF` and never
 * advances on its own when a stream ends.
 *
 * It is also the only place that interprets ICY: the current stream title is overlaid on the
 * current item's metadata, so the notification and every controller read the same title.
 */
internal const val ITEM_ID_EXTRA = "frp.itemId"

@OptIn(UnstableApi::class)
internal class RadioPolicyPlayer(
    private val player: Player,
    private val appName: String,
    private val reconnecting: () -> Boolean = { false },
) : ForwardingSimpleBasePlayer(player) {

    var wrapAround: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            invalidateState()
        }

    private var icyTitle: String? = null
    private var icyMediaId: String? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (icyMediaId != mediaItem?.mediaId) {
                    icyMediaId = mediaItem?.mediaId
                    clearTitle()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player.playerError == null) dropTitleIfIdle()
            }

            override fun onMetadata(metadata: Metadata) {
                for (i in 0 until metadata.length()) {
                    val title = (metadata[i] as? IcyInfo)?.title
                    if (!title.isNullOrEmpty()) {
                        if (title != icyTitle) {
                            icyTitle = title
                            icyMediaId = player.currentMediaItem?.mediaId
                            invalidateState()
                        }
                        return
                    }
                }
            }
        })
    }

    /** A reconnect reload passes through idle and keeps the title; a failed idle waits for the reconnect decision. */
    fun dropTitleIfIdle() {
        if (player.playbackState == Player.STATE_IDLE && !reconnecting()) clearTitle()
    }

    private fun clearTitle() {
        if (icyTitle == null) return
        icyTitle = null
        invalidateState()
    }

    private fun withTitles(state: State): State {
        val index = state.currentMediaItemIndex
        if (index !in state.playlist.indices) return state
        val item = state.playlist[index]
        val station = item.mediaItem.mediaMetadata.title?.toString()?.takeIf { it.isNotEmpty() } ?: appName
        val icy = icyTitle?.takeIf { item.mediaItem.mediaId == icyMediaId }
        val metadata = (item.mediaMetadata ?: item.mediaItem.mediaMetadata).buildUpon()
            .setTitle(icy ?: station)
            .setArtist(if (icy != null) station else appName)
            .setExtras(Bundle().apply { putString(ITEM_ID_EXTRA, item.mediaItem.mediaId) })
            .build()
        val playlist = state.playlist.toMutableList()
        playlist[index] = item.buildUpon().setMediaMetadata(metadata).build()
        return state.buildUpon().setPlaylist(playlist).build()
    }

    override fun getState(): State {
        val state = withTitles(super.getState())
        val stepping = player.mediaItemCount >= 2
        val commands = state.availableCommands.buildUpon()
            .setAll(stepping, *STEP_COMMANDS)
            .build()
        return state.buildUpon()
            .setRepeatMode(if (wrapAround && stepping) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF)
            .setAvailableCommands(if (stepping && !wrapAround) withEndsOf(commands) else commands)
            .build()
    }

    private fun withEndsOf(commands: Player.Commands): Player.Commands {
        val index = player.currentMediaItemIndex
        return commands.buildUpon()
            .setAll(index < player.mediaItemCount - 1, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT)
            .setAll(index > 0, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .build()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (mediaItemIndex != C.INDEX_UNSET && mediaItemIndex >= player.mediaItemCount) {
            return Futures.immediateVoidFuture()
        }
        // The base class re-issues next/previous on ExoPlayer, which runs with REPEAT_MODE_OFF
        // and would not wrap; seek to the index resolved with the reported repeat mode instead.
        if (seekCommand in STEP_COMMANDS || seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS) {
            if (mediaItemIndex != C.INDEX_UNSET && mediaItemIndex != player.currentMediaItemIndex) {
                player.seekToDefaultPosition(mediaItemIndex)
                return Futures.immediateVoidFuture()
            }
        }
        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }

    private fun Player.Commands.Builder.setAll(available: Boolean, vararg commands: Int): Player.Commands.Builder =
        apply { commands.forEach { if (available) add(it) else remove(it) } }

    private companion object {
        val STEP_COMMANDS = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )
    }
}
