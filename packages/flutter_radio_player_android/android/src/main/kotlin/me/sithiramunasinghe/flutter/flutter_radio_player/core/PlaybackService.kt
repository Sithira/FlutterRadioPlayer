package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import androidx.annotation.OptIn
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionResult
import me.sithiramunasinghe.flutter.flutter_radio_player.R
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerError
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayer
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerOptionsInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.StopIntent
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.normalized
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.resolveIconResource
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.selectSource
import java.io.IOException

private val ARTWORK_SCHEMES = listOf("http://", "https://", "asset:///")
private const val STUCK_BUFFERING_TIMEOUT_MS = 10 * 60_000
private const val FOREGROUND_TIMEOUT_RESTORE_MS = 2_000L

@OptIn(UnstableApi::class)
public class PlaybackService : MediaLibraryService() {

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var policyPlayer: RadioPolicyPlayer
    private lateinit var sessionCallback: RadioSessionCallback
    private var carSupport = false
    private var session: MediaLibrarySession? = null

    private var entries: List<Entry> = emptyList()
    @Volatile
    private var sourcesByMediaId: Map<String, RadioSourceInfo> = emptyMap()
    @Volatile
    private var options = RadioPlayerOptionsInfo()
    private var revision = 0L
    private var nextMediaId = 0L
    private var seq = 0L
    private var error: Tagged<RadioPlayerError>? = null
    private var currentMediaId: String? = null
    private var stopping = false
    private val stopIntent = StopIntent()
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
                policyPlayer.dropTitleIfIdle()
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
        val mediaSourceFactory = PerItemMediaSourceFactory(
            sourceFor = { mediaId -> sourcesByMediaId[mediaId] },
            dataSourceFactoryFor = { headers -> trackedDataSourceFactory(this, headers, reconnect) },
        ).setLoadErrorHandlingPolicy(reconnect.loadErrorPolicy)
        exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setStuckBufferingDetectionTimeoutMs(STUCK_BUFFERING_TIMEOUT_MS)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setPauseAtEndOfMediaItems(true)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        exoPlayer.addListener(playerListener)
        exoPlayer.addAnalyticsListener(analyticsListener)

        policyPlayer = RadioPolicyPlayer(
            exoPlayer,
            applicationContext.appLabel(),
            isLive = { !reconnect.isFinite() },
            reconnecting = ::reconnecting,
            onStopRequested = {
                stopIntent.request()
                handler.post { if (isStopped()) removeNotification() }
            },
        )
        carSupport = carSupportEnabled()
        val browseTree = BrowseTree(
            rootTitle = applicationContext.appLabel(),
            stationsTitle = getString(R.string.flutter_radio_player_stations),
            untitledStation = applicationContext.appLabel(),
            artworkUri = { source -> ArtworkRegistry.tokenOf(source)?.let { ArtworkUri.build(this, it) } },
        )
        sessionCallback = RadioSessionCallback(packageName, Process.myUid(), carSupport, sessionHost, browseTree)
        val builder = MediaLibrarySession.Builder(this, policyPlayer, sessionCallback)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            builder.setSessionActivity(
                PendingIntent.getActivity(this, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
        }
        session = builder.build()

        applyNotificationIcon()
        setListener(foregroundListener)

        ServiceLiveness.started()
    }

    private fun applyNotificationIcon() {
        val icon = resolveIconResource(
            name = options.notificationIcon,
            lookup = { name, type -> resources.getIdentifier(name, type, packageName) },
            bundled = R.drawable.ic_radio_notification,
        )
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(icon) })
    }

    private val foregroundListener = object : MediaSessionService.Listener {
        override fun onForegroundServiceStartNotAllowedException() = reconnect.onBackgroundRestricted()
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaLibrarySession? = session

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (isStopped()) {
            // Media3 re-enters the foreground right after this returns, so remove it on the next loop turn
            handler.post { if (isStopped()) removeNotification() }
        } else {
            super.onUpdateNotification(session, startInForegroundRequired)
        }
    }

    private fun removeNotification() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
    }

    private fun isStopped() = stopping ||
        stopIntent.removesNotification(exoPlayer.playbackState == Player.STATE_IDLE, exoPlayer.playWhenReady)

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (options.stopOnTaskRemoved || !(reconnecting || exoPlayer.playWhenReady)) shutDown()
    }

    private fun shutDown() {
        stopping = true
        reconnect.cancel(stopPlayer = true)
        pauseAllPlayersAndStopSelf()
        handler.post { removeNotification() }
    }

    override fun onDestroy() {
        ServiceLiveness.stopped()
        ArtworkRegistry.clear()
        clearListener()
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
            val previousIcon = options.notificationIcon
            options = Wire.options(args)
            if (options.notificationIcon != previousIcon) {
                applyNotificationIcon()
                triggerNotificationUpdate()
            }
            reconnect.giveUpAfterMs = options.reconnectGiveUpAfterMillis
            policyPlayer.wrapAround = options.wrapAround
            return published()
        }

        override fun stateBundle(): Bundle = this@PlaybackService.stateBundle()

        override fun entries(): List<Entry> = this@PlaybackService.entries

        override fun queue(): List<MediaItem> = this@PlaybackService.entries.map(::mediaItem)

        override fun currentIndex(): Int = exoPlayer.currentMediaItemIndex

        override fun restored(): RestoredPlayer? = restoredPlayer()

        override fun publishArtwork(sources: List<RadioSourceInfo>) {
            if (carSupport) ArtworkRegistry.publish(sources)
        }

        override fun adopt(sources: List<RadioSourceInfo>): List<MediaItem> = this@PlaybackService.adopt(sources)
    }

    private fun setSources(sources: List<RadioSourceInfo>, initialIndex: Int?, autoPlay: Boolean): SessionResult {
        if (initialIndex != null && initialIndex !in sources.indices) {
            return SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
        }
        stopping = false
        stopIntent.clear()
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
                stopIntent.request()
                exoPlayer.pause()
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                entries = emptyList()
                sourcesByMediaId = emptyMap()
                clearTagged()
            }
            selection.keepStream -> keepCurrent(sources, oldIndex!!, index)
            else -> {
                exoPlayer.pause()
                exoPlayer.stop()
                installEntries(sources)
                exoPlayer.setMediaItems(entries.map(::mediaItem), index, C.TIME_UNSET)
                clearTagged()
            }
        }
        announceSources()
        if (autoPlay && entries.isNotEmpty()) {
            policyPlayer.reloadIfStale()
            if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()
            exoPlayer.play()
        }
        return published()
    }

    private fun installEntries(sources: List<RadioSourceInfo>) {
        entries = sources.map { Entry(newMediaId(), it) }
        sourcesByMediaId = entries.associate { it.mediaId to it.source }
    }

    private fun announceSources() {
        if (carSupport) ArtworkRegistry.publish(entries.map { it.source })
        session?.run {
            notifyChildrenChanged(BrowseTree.ROOT_ID, if (entries.isEmpty()) 0 else 1, null)
            notifyChildrenChanged(BrowseTree.STATIONS_ID, entries.distinctBy { it.source.id }.size, null)
        }
    }

    private fun restoredPlayer(): RestoredPlayer? {
        val provider = RadioPlayer.restoreProvider ?: return null
        val restored = try {
            provider.restore(applicationContext)
        } catch (_: Exception) {
            null
        }
        return restored?.let(::normalized)
    }

    private fun adopt(sources: List<RadioSourceInfo>): List<MediaItem> {
        stopping = false
        stopIntent.clear()
        installEntries(sources)
        clearTagged()
        announceSources()
        published()
        return entries.map(::mediaItem)
    }

    private fun keepCurrent(sources: List<RadioSourceInfo>, current: Int, index: Int) {
        val kept = entries[current]
        val newEntries = sources.mapIndexed { i, source ->
            if (i == index) Entry(kept.mediaId, source) else Entry(newMediaId(), source)
        }
        sourcesByMediaId = newEntries.associate { it.mediaId to it.source }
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
        val artwork = source.artworkUri ?: source.artwork?.takeIf { artwork -> ARTWORK_SCHEMES.any(artwork::startsWith) }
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
        error = null
    }

    private fun published(): SessionResult {
        revision++
        publish()
        return SessionResult(SessionResult.RESULT_SUCCESS, Wire.revisionResult(revision))
    }

    private fun stateBundle(): Bundle =
        Wire.stateBundle(ServiceState(revision, entries, options, error, reconnecting))

    private fun publish() {
        val session = session ?: return
        val extras = stateBundle()
        session.connectedControllers.filter { sessionCallback.isEngine(session, it) }.forEach { session.setSessionExtras(it, extras) }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mediaId = mediaItem?.mediaId
            if (mediaId == currentMediaId) return
            currentMediaId = mediaId
            if (error != null || reconnecting) {
                clearTagged()
                publish()
            }
        }

        override fun onPlayerError(playbackError: PlaybackException) {
            if (currentMediaId == null) return
            reconnect.onPlayerError(playbackError)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_IDLE) stopIntent.clear()
            reconnect.onPlaybackStateChanged()
            when {
                exoPlayer.playbackState != Player.STATE_IDLE && error != null && !reconnecting -> {
                    error = null
                    publish()
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) {
                stopping = false
                stopIntent.clear()
            }
            val consumed = reconnect.onPlayWhenReadyChanged(playWhenReady, reason)
            policyPlayer.dropTitleIfIdle()
            if (consumed) return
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
