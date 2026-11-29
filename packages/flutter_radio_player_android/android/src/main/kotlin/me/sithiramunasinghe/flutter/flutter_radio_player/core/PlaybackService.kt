package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionResult
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerError
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerOptionsInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.selectSource
import java.io.IOException

private const val STUCK_BUFFERING_TIMEOUT_MS = 10 * 60_000
private const val FOREGROUND_TIMEOUT_RESTORE_MS = 2_000L

@OptIn(UnstableApi::class)
public class PlaybackService : MediaLibraryService() {

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var policyPlayer: RadioPolicyPlayer
    private lateinit var sessionCallback: RadioSessionCallback
    private var session: MediaLibrarySession? = null

    private var entries: List<Entry> = emptyList()
    @Volatile
    private var options = RadioPlayerOptionsInfo()
    private var revision = 0L
    private var nextMediaId = 0L
    private var seq = 0L
    private var nowPlaying: Tagged<String>? = null
    private var error: Tagged<RadioPlayerError>? = null
    private var currentMediaId: String? = null
    private val reconnecting get() = reconnect.reconnecting
    private val handler = Handler(Looper.getMainLooper())

    private val reconnect = ReconnectController(
        player = { exoPlayer },
        host = object : ReconnectController.Host {
            override fun onReconnecting(error: RadioPlayerError) {
                val mediaId = currentMediaId ?: return
                this@PlaybackService.error = Tagged(mediaId, error, ++seq)
                publish()
            }

            override fun onGaveUp(error: RadioPlayerError, afterRetries: Boolean) {
                val mediaId = currentMediaId ?: return
                this@PlaybackService.error = Tagged(mediaId, error, ++seq)
                publish()
                if (afterRetries) leaveForeground()
            }

            override fun onRecovered() {
                error = null
                publish()
            }
        },
        handler = handler,
        keepAwake = ::keepAwake,
        releaseAwake = ::releaseAwake,
    )

    private val reconnectWakeLock by lazy {
        (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "frp:reconnect")
            .apply { setReferenceCounted(false) }
    }

    private fun keepAwake(timeoutMs: Long) = reconnectWakeLock.acquire(timeoutMs)

    private fun releaseAwake() {
        if (reconnectWakeLock.isHeld) reconnectWakeLock.release()
    }

    override fun onCreate() {
        super.onCreate()
        reconnect.giveUpAfterMs = options.reconnectGiveUpAfterMillis
        val dataSourceFactory = DefaultDataSource.Factory(this).setTransferListener(reconnect.transferListener)
        exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(reconnect.responses.decorate(dataSourceFactory)).setLoadErrorHandlingPolicy(reconnect.loadErrorPolicy),
            )
            .setStuckBufferingDetectionTimeoutMs(STUCK_BUFFERING_TIMEOUT_MS)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setPauseAtEndOfMediaItems(true)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer.addListener(playerListener)
        exoPlayer.addAnalyticsListener(analyticsListener)

        policyPlayer = RadioPolicyPlayer(exoPlayer)
        sessionCallback = RadioSessionCallback(packageName, Process.myUid(), sessionHost)
        val builder = MediaLibrarySession.Builder(this, policyPlayer, sessionCallback)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            builder.setSessionActivity(
                PendingIntent.getActivity(this, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
        }
        session = builder.build()

        val notificationProvider = DefaultMediaNotificationProvider(this)
        notificationProvider.setSmallIcon(packageManager.getApplicationInfo(packageName, 0).icon)
        setMediaNotificationProvider(notificationProvider)

        ServiceLiveness.started()
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (options.stopOnTaskRemoved) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        ServiceLiveness.stopped()
        reconnect.release()
        handler.removeCallbacksAndMessages(null)
        exoPlayer.removeListener(playerListener)
        exoPlayer.removeAnalyticsListener(analyticsListener)
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private val sessionHost = object : RadioSessionCallback.Host {
        override fun setSources(args: Bundle): SessionResult =
            this@PlaybackService.setSources(Wire.sources(args), Wire.initialIndex(args), Wire.autoPlay(args))

        override fun setOptions(args: Bundle): SessionResult {
            options = Wire.options(args)
            reconnect.giveUpAfterMs = options.reconnectGiveUpAfterMillis
            policyPlayer.wrapAround = options.wrapAround
            return published()
        }

        override fun stateBundle(): Bundle = this@PlaybackService.stateBundle()
    }

    private fun setSources(sources: List<RadioSourceInfo>, initialIndex: Int?, autoPlay: Boolean): SessionResult {
        if (initialIndex != null && initialIndex !in sources.indices) {
            return SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
        }
        val oldIndex = if (exoPlayer.mediaItemCount > 0) exoPlayer.currentMediaItemIndex else null
        val selection = selectSource(
            old = entries.map { it.source },
            oldIndex = oldIndex,
            new = sources,
            initialIndex = initialIndex,
            id = RadioSourceInfo::id,
            sameStream = RadioSourceInfo::sameStream,
        )
        val index = selection.index
        when {
            index == null -> {
                exoPlayer.pause()
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                entries = emptyList()
                clearTagged()
            }
            selection.keepStream -> keepCurrent(sources, oldIndex!!, index)
            else -> {
                exoPlayer.pause()
                exoPlayer.stop()
                entries = sources.map { Entry(newMediaId(), it) }
                exoPlayer.setMediaItems(entries.map(::mediaItem), index, C.TIME_UNSET)
                clearTagged()
            }
        }
        if (autoPlay && entries.isNotEmpty()) {
            if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()
            exoPlayer.play()
        }
        return published()
    }

    private fun keepCurrent(sources: List<RadioSourceInfo>, current: Int, index: Int) {
        val kept = entries[current]
        val newEntries = sources.mapIndexed { i, source ->
            if (i == index) Entry(kept.mediaId, source) else Entry(newMediaId(), source)
        }
        if (current + 1 < exoPlayer.mediaItemCount) exoPlayer.removeMediaItems(current + 1, exoPlayer.mediaItemCount)
        if (current > 0) exoPlayer.removeMediaItems(0, current)
        exoPlayer.addMediaItems(0, newEntries.subList(0, index).map(::mediaItem))
        exoPlayer.addMediaItems(newEntries.subList(index + 1, newEntries.size).map(::mediaItem))
        val newCurrent = newEntries[index].source
        if (newCurrent.title != kept.source.title || newCurrent.artwork != kept.source.artwork) {
            exoPlayer.replaceMediaItem(index, mediaItem(newEntries[index]))
        }
        entries = newEntries
    }

    private fun mediaItem(entry: Entry): MediaItem {
        val source = entry.source
        val artwork = source.artworkUri ?: source.artwork?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        return MediaItem.Builder()
            .setMediaId(entry.mediaId)
            .setUri(source.url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(source.title)
                    .setArtworkUri(artwork?.toUri())
                    .build(),
            )
            .build()
    }

    private fun newMediaId(): String = "frp-${nextMediaId++}"

    private fun clearTagged() {
        reconnect.cancel(stopPlayer = false)
        nowPlaying = null
        error = null
    }

    private fun published(): SessionResult {
        revision++
        publish()
        return SessionResult(SessionResult.RESULT_SUCCESS, Wire.revisionResult(revision))
    }

    private fun stateBundle(): Bundle =
        Wire.stateBundle(ServiceState(revision, entries, options, nowPlaying, error, reconnecting))

    private fun publish() {
        val session = session ?: return
        val extras = stateBundle()
        session.connectedControllers.filter(sessionCallback::isTrusted).forEach { session.setSessionExtras(it, extras) }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mediaId = mediaItem?.mediaId
            if (mediaId == currentMediaId) return
            currentMediaId = mediaId
            if (nowPlaying != null || error != null || reconnecting) {
                clearTagged()
                publish()
            }
        }

        override fun onMetadata(metadata: Metadata) {
            val mediaId = currentMediaId ?: return
            for (i in 0 until metadata.length()) {
                val title = (metadata[i] as? IcyInfo)?.title
                if (!title.isNullOrEmpty()) {
                    nowPlaying = Tagged(mediaId, title, ++seq)
                    publish()
                    return
                }
            }
        }

        override fun onPlayerError(playbackError: PlaybackException) {
            if (currentMediaId == null) return
            reconnect.onPlayerError(playbackError)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            reconnect.onPlaybackStateChanged()
            when {
                exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.playerError == null && nowPlaying != null && !reconnecting -> {
                    nowPlaying = null
                    publish()
                }
                exoPlayer.playbackState != Player.STATE_IDLE && error != null && !reconnecting -> {
                    error = null
                    publish()
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reconnect.onPlayWhenReadyChanged(playWhenReady, reason)) return
            if (error != null && !reconnecting) {
                error = null
                publish()
            }
        }
    }

    private fun leaveForeground() {
        setForegroundServiceTimeoutMs(0)
        handler.postDelayed(
            { setForegroundServiceTimeoutMs(DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS) },
            FOREGROUND_TIMEOUT_RESTORE_MS,
        )
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: IOException,
            wasCanceled: Boolean,
        ) {
            if (currentMediaId != null) reconnect.onLoadError(error)
        }
    }
}
