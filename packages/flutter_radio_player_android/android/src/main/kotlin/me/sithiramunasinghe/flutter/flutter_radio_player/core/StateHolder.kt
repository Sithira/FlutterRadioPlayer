package me.sithiramunasinghe.flutter.flutter_radio_player.core

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.PlaybackStatus
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerSnapshot
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.PlayerFacts
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.statusOf

/** The player facts a snapshot is built from; implemented over a `MediaController`. */
internal interface PlayerView {
    val mediaItemCount: Int
    fun mediaIdAt(index: Int): String
    val currentIndex: Int
    val playWhenReady: Boolean
    val isPlaying: Boolean
    val volume: Float
    val isIdle: Boolean
    val mediaTitle: String?
    val mediaTitleItemId: String?
}

internal class StateHolder(private val appName: String) {
    var service: ServiceState? = null
    private var errorClearedThrough = -1L

    /** `null` while the controller's timeline and the service's list disagree. */
    fun snapshot(view: PlayerView): RadioPlayerSnapshot? {
        val entries = service?.entries.orEmpty()
        val count = view.mediaItemCount
        if (count != entries.size || (0 until count).any { view.mediaIdAt(it) != entries[it].mediaId }) return null
        if (count == 0) return RadioPlayerSnapshot(PlaybackStatus.IDLE, emptyList(), null, null, view.volume, null)

        val index = view.currentIndex.coerceIn(0, count - 1)
        val mediaId = entries[index].mediaId
        val stationTitle = entries[index].source.title?.takeIf { it.isNotEmpty() } ?: appName
        val error = service?.error?.takeIf { it.mediaId == mediaId && it.seq > errorClearedThrough }?.value
        val titleLive = service?.reconnecting == true || (!view.isIdle && error == null)
        val title = view.mediaTitle?.takeIf {
            titleLive && it.isNotEmpty() && it != stationTitle && view.mediaTitleItemId == mediaId
        }
        val status = statusOf(
            PlayerFacts(
                hasSources = true,
                reconnectPending = error != null && service?.reconnecting == true,
                failed = error != null,
                playRequested = view.playWhenReady,
                rendering = view.isPlaying,
            ),
        )
        return RadioPlayerSnapshot(status, entries.map { it.source }, index, title, view.volume, error)
    }

    /** Hides the error the service has not cleared yet, after a command that clears it. */
    fun clearErrorLocally() {
        service?.error?.let { errorClearedThrough = maxOf(errorClearedThrough, it.seq) }
    }
}
