package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.hls.HlsManifest
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerError
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ReconnectScheduler
import java.io.IOException

private const val RECOVERY_POLL_MS = 500L
private const val AWAKE_AFTER_RELOAD_MS = 5_000L
private const val STREAM_ENDED = "The stream ended"

internal class ReconnectController(
    private val player: () -> Player,
    private val host: Host,
    private val handler: Handler,
    private val scheduler: ReconnectScheduler = ReconnectScheduler(SystemClock::elapsedRealtime),
    private val keepAwake: (Long) -> Unit = {},
    private val releaseAwake: () -> Unit = {},
) {
    interface Host {
        fun onReconnecting(error: RadioPlayerError)
        fun onGaveUp(error: RadioPlayerError, afterRetries: Boolean)
        fun onRecovered()
    }

    @Volatile
    var giveUpAfterMs: Long = 5 * 60_000L

    val responses = ResponseTracker()

    val loadErrorPolicy = ReconnectLoadErrorPolicy(scheduler) { giveUpAfterMs }

    val transferListener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            if (isNetwork) handler.post(::onConnected)
        }

        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = Unit

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }

    var reconnecting = false
        private set
    private var gaveUp = false
    private var lastError: RadioPlayerError? = null
    private var ownPauses = 0
    private var reloadScheduled = false

    private val reload = Runnable {
        reloadScheduled = false
        if (!reconnecting) return@Runnable
        val player = player()
        reloadPlayer(player)
        player.playWhenReady = true
        keepAwake(AWAKE_AFTER_RELOAD_MS)
    }

    private val recoveryCheck = object : Runnable {
        override fun run() {
            if (!reconnecting) return
            when {
                scheduler.isStable() && player().isPlaying -> recover()
                scheduler.hasConnected() -> handler.postDelayed(this, RECOVERY_POLL_MS)
            }
        }
    }

    fun onLoadError(error: IOException) {
        if (!player().playWhenReady) {
            scheduler.reset()
            player().stop()
            return
        }
        if (loadErrorPolicy.lastRetryDelayMs == null) return
        beginReconnecting(RadioPlayerError(classifyLoadError(error).code, describe(error)))
    }

    fun onPlayerError(error: PlaybackException) {
        if (!player().playWhenReady) return
        val classification = classify(error)
        val failure = RadioPlayerError(classification.code, describe(error))
        if (classification.retryable) handleLoss(failure) else fail(failure)
    }

    fun onPlaybackStateChanged() {
        val player = player()
        when {
            player.playbackState == Player.STATE_ENDED && player.playWhenReady && !endedByCompletion() ->
                handleLoss(RadioPlayerError(RadioPlayerErrorCode.NETWORK, STREAM_ENDED))
            player.playbackState != Player.STATE_IDLE && gaveUp -> {
                gaveUp = false
                scheduler.reset()
            }
        }
    }

    fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int): Boolean {
        if (!playWhenReady && ownPauses > 0) {
            ownPauses--
            return true
        }
        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
            if (endedByCompletion()) {
                player().seekToDefaultPosition()
            } else {
                handleLoss(RadioPlayerError(RadioPlayerErrorCode.NETWORK, STREAM_ENDED))
            }
            return true
        }
        if (!playWhenReady) cancel(stopPlayer = true) else if (!reconnecting) scheduler.reset()
        return false
    }

    fun cancel(stopPlayer: Boolean) {
        val wasReconnecting = reconnecting
        reconnecting = false
        gaveUp = false
        lastError = null
        removeCallbacks()
        scheduler.reset()
        if (wasReconnecting && stopPlayer) player().stop()
    }

    fun onBackgroundRestricted() =
        fail(RadioPlayerError(RadioPlayerErrorCode.BACKGROUND_RESTRICTED, "The system did not allow the playback service to run in the foreground"))

    fun release() {
        ownPauses = 0
        reconnecting = false
        removeCallbacks()
    }

    fun isFinite(): Boolean {
        val player = player()
        val manifest = player.currentManifest
        if (manifest is HlsManifest) return manifest.mediaPlaylist.hasEndTag
        val uri = player.currentMediaItem?.localConfiguration?.uri ?: return false
        return responses.hasKnownLength(uri)
    }

    private fun endedByCompletion(): Boolean {
        val player = player()
        val manifest = player.currentManifest
        if (manifest is HlsManifest) return manifest.mediaPlaylist.hasEndTag
        val uri = player.currentMediaItem?.localConfiguration?.uri ?: return false
        return responses.isCompleteKnownLength(uri)
    }

    private fun onConnected() {
        if (!reconnecting) return
        if (!scheduler.connected()) return
        handler.removeCallbacks(recoveryCheck)
        handler.postDelayed(recoveryCheck, RECOVERY_POLL_MS)
    }

    private fun handleLoss(error: RadioPlayerError) {
        if (reloadScheduled) return
        val delayMs = scheduler.nextDelayMs(giveUpAfterMs)
        if (delayMs == null) {
            giveUp(error)
            return
        }
        beginReconnecting(error)
        handler.removeCallbacks(reload)
        keepAwake(delayMs + AWAKE_AFTER_RELOAD_MS)
        reloadScheduled = true
        handler.postDelayed(reload, delayMs)
    }

    private fun beginReconnecting(error: RadioPlayerError) {
        handler.removeCallbacks(recoveryCheck)
        if (reconnecting && lastError == error) return
        reconnecting = true
        gaveUp = false
        lastError = error
        host.onReconnecting(error)
    }

    private fun giveUp(error: RadioPlayerError) {
        val afterRetries = reconnecting
        reconnecting = false
        gaveUp = true
        lastError = null
        removeCallbacks()
        park()
        host.onGaveUp(error, afterRetries)
    }

    private fun fail(error: RadioPlayerError) {
        reconnecting = false
        gaveUp = false
        lastError = null
        removeCallbacks()
        scheduler.reset()
        park()
        host.onGaveUp(error, false)
    }

    private fun park() {
        val player = player()
        player.stop()
        if (player.playWhenReady) {
            ownPauses++
            player.pause()
        }
    }

    private fun recover() {
        reconnecting = false
        lastError = null
        scheduler.reset()
        releaseAwake()
        host.onRecovered()
    }

    private fun removeCallbacks() {
        handler.removeCallbacks(reload)
        handler.removeCallbacks(recoveryCheck)
        reloadScheduled = false
        releaseAwake()
    }
}

internal fun reloadPlayer(player: Player) {
    player.stop()
    player.seekToDefaultPosition()
    player.prepare()
}
