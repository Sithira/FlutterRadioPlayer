package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.test.utils.FakeRenderer
import androidx.media3.test.utils.TestExoPlayerBuilder
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerError
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ReconnectScheduler
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

private fun wav(seconds: Int): ByteArray {
    val rate = 8000
    val data = ByteArray(rate * 2 * seconds)
    val header = Buffer()
        .writeUtf8("RIFF").writeIntLe(36 + data.size).writeUtf8("WAVE")
        .writeUtf8("fmt ").writeIntLe(16).writeShortLe(1).writeShortLe(1)
        .writeIntLe(rate).writeIntLe(rate * 2).writeShortLe(2).writeShortLe(16)
        .writeUtf8("data").writeIntLe(data.size)
        .readByteArray()
    return header + data
}

private fun endingLiveStream(seconds: Int = 1): MockResponse = MockResponse().setChunkedBody(Buffer().write(wav(seconds)), 4096)

private fun finiteFile(seconds: Int = 1): MockResponse = MockResponse().setBody(Buffer().write(wav(seconds)))

private fun adtsSegment(frames: Int): ByteArray {
    val frameLength = 100
    val out = Buffer()
    repeat(frames) {
        out.writeByte(0xFF).writeByte(0xF1).writeByte(0x50)
        out.writeByte(0x40 or (frameLength shr 11)).writeByte((frameLength shr 3) and 0xFF)
        out.writeByte(((frameLength and 7) shl 5) or 0x1F).writeByte(0xFC)
        out.write(ByteArray(frameLength - 7))
    }
    return out.readByteArray()
}

private fun hlsPlaylist(ended: Boolean): String = buildString {
    appendLine("#EXTM3U")
    appendLine("#EXT-X-VERSION:3")
    appendLine("#EXT-X-TARGETDURATION:1")
    appendLine("#EXT-X-MEDIA-SEQUENCE:0")
    if (ended) appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
    repeat(3) {
        appendLine("#EXTINF:0.99,")
        appendLine("seg$it.aac")
    }
    if (ended) appendLine("#EXT-X-ENDLIST")
}

private fun liveStream(): MockResponse = MockResponse().setChunkedBody(Buffer().write(wav(60)), 4096)

private fun nowMs(): Long = System.nanoTime() / 1_000_000

@RunWith(RobolectricTestRunner::class)
class ReconnectControllerTest {
    private val server = MockWebServer()
    private val requests = AtomicInteger()
    private var script: (Int) -> MockResponse = { liveStream() }
    private val events = mutableListOf<String>()
    private val loadStates = mutableListOf<Int>()
    private val playWhenReadyChanges = mutableListOf<Boolean>()
    private val ownPauseResults = mutableListOf<Boolean>()
    private lateinit var player: ExoPlayer
    private lateinit var controller: ReconnectController

    private val host = object : ReconnectController.Host {
        override fun onReconnecting(error: RadioPlayerError) {
            events += "reconnecting:${error.code}"
        }

        override fun onGaveUp(error: RadioPlayerError, afterRetries: Boolean) {
            events += "gaveUp:${error.code}:$afterRetries"
        }

        override fun onRecovered() {
            events += "recovered"
        }
    }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = script(requests.incrementAndGet())
        }
        server.start()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.release()
        if (::player.isInitialized) player.release()
        server.shutdown()
    }

    private val awakeRequests = mutableListOf<Long>()
    private var awakeReleases = 0

    private fun start(
        giveUpAfterMs: Long = 600,
        stableAfterMs: Long = 300,
        play: Boolean = true,
        paths: List<String> = listOf("/stream"),
        clock: () -> Long = ::nowMs,
    ) {
        controller = ReconnectController(
            player = { player },
            host = host,
            handler = Handler(Looper.getMainLooper()),
            scheduler = ReconnectScheduler(clock, initialDelayMs = 20, maxDelayMs = 100, stableAfterMs = stableAfterMs),
            keepAwake = { awakeRequests += it },
            releaseAwake = { awakeReleases++ },
        )
        controller.giveUpAfterMs = giveUpAfterMs
        val http = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(2_000)
            .setReadTimeoutMs(2_000)
            .setTransferListener(controller.transferListener)
        val sources = paths.map { path ->
            ProgressiveMediaSource.Factory(controller.responses.decorate(http), DefaultExtractorsFactory())
                .setLoadErrorHandlingPolicy(controller.loadErrorPolicy)
                .createMediaSource(MediaItem.fromUri(server.url(path).toString()))
        }
        player = TestExoPlayerBuilder(RuntimeEnvironment.getApplication())
            .setClock(Clock.DEFAULT)
            .setRenderers(FakeRenderer(C.TRACK_TYPE_AUDIO))
            .build()
        player.pauseAtEndOfMediaItems = true
        player.addAnalyticsListener(loadErrorForwarder())
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = controller.onPlayerError(error)

            override fun onPlaybackStateChanged(playbackState: Int) {
                loadStates += playbackState
                controller.onPlaybackStateChanged()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playWhenReadyChanges += playWhenReady
                ownPauseResults += controller.onPlayWhenReadyChanged(playWhenReady, reason)
            }
        })
        player.setMediaSources(sources)
        player.playWhenReady = play
        player.prepare()
    }

    private fun loadErrorForwarder() = object : AnalyticsListener {
        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: IOException,
            wasCanceled: Boolean,
        ) {
            controller.onLoadError(error)
        }
    }

    private fun pumpUntil(limitMs: Long = 30_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + limitMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: events=$events requests=${requests.get()} states=$loadStates" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(1)
        }
    }

    private fun pumpFor(ms: Long) {
        val until = System.currentTimeMillis() + ms
        pumpUntil(limitMs = ms + 5_000) { System.currentTimeMillis() >= until }
    }

    @Test
    fun dropThenRecoveryReportsReconnectingThenRecoveredWithoutGivingUp() {
        script = { n -> if (n <= 3) MockResponse().setResponseCode(503) else liveStream() }
        start(giveUpAfterMs = 10_000)
        pumpUntil { "recovered" in events }
        assertEquals(listOf("reconnecting:HTTP_STATUS", "recovered"), events)
        assertFalse(controller.reconnecting)
        assertEquals(4, requests.get())
    }

    @Test
    fun midStreamDropIsReportedAndRecovers() {
        script = { n ->
            if (n == 1) liveStream().setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else liveStream()
        }
        start(giveUpAfterMs = 10_000)
        pumpUntil { "recovered" in events }
        assertEquals("reconnecting", events.first().substringBefore(':'))
        assertTrue(events.none { it.startsWith("gaveUp") })
    }

    @Test
    fun cleanServerCloseEndsThePlayerAndIsReloadedFromEnded() {
        script = { n -> if (n == 1) endingLiveStream() else liveStream() }
        start(giveUpAfterMs = 10_000)
        pumpUntil { "recovered" in events }
        assertEquals(listOf("reconnecting:NETWORK", "recovered"), events)
        assertTrue(Player.STATE_ENDED in loadStates)
        assertTrue(requests.get() >= 2)
        assertTrue(player.isPlaying)
    }

    @Test
    fun reloadFromEndedPlaysAgain() {
        script = { n -> if (n == 1) endingLiveStream() else liveStream() }
        start(play = false)
        player.playWhenReady = true
        pumpUntil { player.playbackState == Player.STATE_ENDED }
        reloadPlayer(player)
        pumpUntil { player.playbackState == Player.STATE_READY && requests.get() >= 2 }
        assertTrue(player.isPlaying)
    }

    @Test
    fun aRefusedForegroundStartIsFatalAndParksThePlayer() {
        start()
        pumpUntil { player.playbackState == Player.STATE_READY }
        controller.onBackgroundRestricted()
        pumpUntil { !player.playWhenReady }
        assertEquals(listOf("gaveUp:BACKGROUND_RESTRICTED:false"), events)
        assertEquals(Player.STATE_IDLE, player.playbackState)
    }

    @Test
    fun reloadFromIdleAfterAFatalErrorPlaysAgain() {
        script = { n -> if (n == 1) MockResponse().setResponseCode(404) else liveStream() }
        start()
        pumpUntil { player.playerError != null }
        assertEquals(Player.STATE_IDLE, player.playbackState)
        player.playWhenReady = true
        reloadPlayer(player)
        pumpUntil { player.playbackState == Player.STATE_READY }
        assertNull(player.playerError)
        assertTrue(player.isPlaying)
    }

    @Test
    fun cleanCloseWithSeveralSourcesReloadsTheSameSourceInsteadOfAdvancing() {
        val paths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path!!
                val first = paths.count { it == "/s0" } == 1
                return if (request.path == "/s0" && first) endingLiveStream() else liveStream()
            }
        }
        start(giveUpAfterMs = 10_000, paths = listOf("/s0", "/s1", "/s2"))
        val indexes = mutableSetOf<Int>()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                indexes += player.currentMediaItemIndex
            }
        })
        pumpUntil { "recovered" in events }
        assertEquals(listOf("reconnecting:NETWORK", "recovered"), events)
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue("advanced: $indexes", indexes.none { it != 0 })
        assertTrue(player.isPlaying)
    }

    @Test
    fun nextAndPreviousStillWrapWhilePausingAtTheEndOfItems() {
        script = { liveStream() }
        start(paths = listOf("/s0", "/s1", "/s2"))
        val policyPlayer = RadioPolicyPlayer(player, "App")
        pumpUntil { player.playbackState == Player.STATE_READY }
        policyPlayer.seekToNextMediaItem()
        pumpUntil { player.currentMediaItemIndex == 1 }
        policyPlayer.seekToPreviousMediaItem()
        policyPlayer.seekToPreviousMediaItem()
        pumpUntil { player.currentMediaItemIndex == 2 }
        policyPlayer.seekToNextMediaItem()
        pumpUntil { player.currentMediaItemIndex == 0 }
        assertTrue(events.isEmpty())
    }

    @Test
    fun repeatedTransferStartsDoNotRestartTheStableWindow() {
        var now = 0L
        script = { liveStream() }
        start(giveUpAfterMs = 60_000, stableAfterMs = 1_000, clock = { now })
        pumpUntil { player.playbackState == Player.STATE_READY }
        controller.loadErrorPolicy.getRetryDelayMsFor(
            androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo(
                LoadEventInfo(1, androidx.media3.datasource.DataSpec(android.net.Uri.parse("http://x/s")), android.net.Uri.parse("http://x/s"), emptyMap(), 0, 0, 0),
                MediaLoadData(C.DATA_TYPE_MEDIA),
                java.net.ConnectException("down"),
                1,
            ),
        )
        controller.onLoadError(java.net.ConnectException("down"))
        assertEquals(listOf("reconnecting:NETWORK"), events)
        repeat(6) {
            controller.transferListener.onTransferStart(
                DefaultHttpDataSource.Factory().createDataSource(), androidx.media3.datasource.DataSpec(android.net.Uri.parse("http://x/seg")), true,
            )
            now += 400
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        }
        assertTrue(events.toString(), "recovered" in events)
    }

    @Test
    fun aLoadErrorWhilePausedDoesNotLeaveAStaleBudget() {
        var now = 0L
        script = { liveStream() }
        start(giveUpAfterMs = 10_000, play = false, clock = { now })
        val info = androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(1, androidx.media3.datasource.DataSpec(android.net.Uri.parse("http://x/s")), android.net.Uri.parse("http://x/s"), emptyMap(), 0, 0, 0),
            MediaLoadData(C.DATA_TYPE_MEDIA),
            java.net.ConnectException("down"),
            1,
        )
        controller.loadErrorPolicy.getRetryDelayMsFor(info)
        controller.onLoadError(java.net.ConnectException("down"))
        assertTrue(events.isEmpty())

        player.playWhenReady = true
        shadowOf(Looper.getMainLooper()).idle()
        now += 60_000
        assertTrue(controller.loadErrorPolicy.getRetryDelayMsFor(info) != C.TIME_UNSET)
        controller.onLoadError(java.net.ConnectException("down"))
        assertEquals(listOf("reconnecting:NETWORK"), events)
    }

    private fun pausedAtTheEnd() = player.playbackState != Player.STATE_IDLE && !player.playWhenReady && player.currentPosition < 500

    @Test
    fun aFileWithAKnownLengthStopsAtItsEndWithoutReconnecting() {
        script = { finiteFile() }
        start(giveUpAfterMs = 10_000)
        pumpUntil { !player.playWhenReady }
        pumpUntil { pausedAtTheEnd() && player.playbackState == Player.STATE_READY }
        pumpFor(500)
        assertTrue(events.toString(), events.isEmpty())
        assertEquals(0, player.currentMediaItemIndex)
        player.play()
        pumpUntil { player.isPlaying }
        pumpUntil { !player.playWhenReady }
        pumpFor(300)
        assertTrue(events.toString(), events.isEmpty())
    }

    @Test
    fun aFiniteSourceDoesNotAdvanceToTheNextSource() {
        script = { finiteFile() }
        start(giveUpAfterMs = 10_000, paths = listOf("/s0", "/s1", "/s2"))
        pumpUntil { !player.playWhenReady }
        pumpFor(800)
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(events.isEmpty())
        player.seekToNextMediaItem()
        pumpUntil { player.currentMediaItemIndex == 1 }
    }

    @Test
    fun aTruncatedFileIsALostConnection() {
        script = { n -> if (n == 1) finiteFile(2).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else liveStream() }
        start(giveUpAfterMs = 10_000)
        pumpUntil { "recovered" in events }
        assertEquals(listOf("reconnecting:NETWORK", "recovered"), events)
    }

    @Test
    fun aShoutcastStreamDeclaringALengthIsStillLive() {
        script = { n -> if (n == 1) finiteFile().addHeader("icy-name", "Station") else liveStream() }
        start()
        pumpUntil { "recovered" in events }
        assertEquals("reconnecting:NETWORK", events.first())
    }

    @Test
    fun aStreamWithoutALengthIsReconnectedWhenItEnds() {
        script = { n -> if (n == 1) endingLiveStream() else liveStream() }
        start(giveUpAfterMs = 10_000)
        pumpUntil { "recovered" in events }
        assertEquals(listOf("reconnecting:NETWORK", "recovered"), events)
    }

    @Test
    fun aPreloadedFiniteNextSourceDoesNotMakeTheCurrentLiveSourceFinite() {
        val firstLive = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/s1" -> finiteFile(5)
                firstLive.incrementAndGet() == 1 -> endingLiveStream()
                else -> liveStream()
            }
        }
        start(giveUpAfterMs = 10_000, paths = listOf("/s0", "/s1"))
        pumpUntil { "recovered" in events }
        assertEquals(listOf("reconnecting:NETWORK", "recovered"), events)
        assertEquals(0, player.currentMediaItemIndex)
    }

    private var hlsDown = false

    private fun startHls(ended: Boolean) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                hlsDown -> MockResponse().setResponseCode(503)
                request.path == "/index.m3u8" -> MockResponse().setBody(hlsPlaylist(ended)).setHeader("Content-Type", "application/vnd.apple.mpegurl")
                request.path!!.endsWith(".aac") -> MockResponse().setBody(Buffer().write(adtsSegment(40)))
                else -> MockResponse().setResponseCode(404)
            }
        }
        controller = ReconnectController(
            player = { player },
            host = host,
            handler = Handler(Looper.getMainLooper()),
            scheduler = ReconnectScheduler(::nowMs, initialDelayMs = 20, maxDelayMs = 100, stableAfterMs = 200),
        )
        controller.giveUpAfterMs = 5_000
        val http = DefaultHttpDataSource.Factory().setTransferListener(controller.transferListener)
        val source = androidx.media3.exoplayer.hls.HlsMediaSource.Factory(controller.responses.decorate(http))
            .setLoadErrorHandlingPolicy(controller.loadErrorPolicy)
            .createMediaSource(MediaItem.fromUri(server.url("/index.m3u8").toString()))
        player = TestExoPlayerBuilder(RuntimeEnvironment.getApplication())
            .setClock(Clock.DEFAULT)
            .setRenderers(FakeRenderer(C.TRACK_TYPE_AUDIO))
            .build()
        player.pauseAtEndOfMediaItems = true
        player.addAnalyticsListener(loadErrorForwarder())
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                events += "playerError:${error.errorCodeName}"
                controller.onPlayerError(error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                loadStates += playbackState
                controller.onPlaybackStateChanged()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                controller.onPlayWhenReadyChanged(playWhenReady, reason)
            }
        })
        player.setMediaSource(source)
        player.playWhenReady = true
        player.prepare()
    }

    @Test
    fun anEndedHlsPlaylistStopsAtItsEnd() {
        startHls(ended = true)
        pumpUntil { Player.STATE_ENDED in loadStates }
        pumpFor(1_000)
        assertTrue(events.toString(), events.isEmpty())
        assertFalse(player.playWhenReady)
    }

    @Test
    fun aLiveHlsPlaylistStillReconnectsOnLoss() {
        startHls(ended = false)
        pumpUntil { player.playbackState == Player.STATE_READY }
        pumpFor(300)
        assertTrue(events.isEmpty())
        hlsDown = true
        pumpUntil { events.any { it.startsWith("reconnecting") } }
    }

    @Test
    fun aPendingReloadKeepsTheCpuAwakeUntilRecovery() {
        script = { n -> if (n == 1) endingLiveStream() else liveStream() }
        start(giveUpAfterMs = 10_000)
        pumpUntil { "recovered" in events }
        assertTrue(awakeRequests.isNotEmpty())
        assertTrue(awakeReleases > 0)
    }

    private fun assertNull(value: Any?) = org.junit.Assert.assertNull(value)

    @Test
    fun notFoundIsPublishedAfterASingleRequest() {
        script = { MockResponse().setResponseCode(404) }
        start(giveUpAfterMs = 10_000)
        pumpUntil { events.isNotEmpty() }
        pumpFor(300)
        assertEquals(listOf("gaveUp:HTTP_STATUS:false"), events)
        assertEquals(1, requests.get())
        pumpUntil { !player.playWhenReady }
    }

    @Test
    fun serviceUnavailableRetriesUntilTheBudgetThenGivesUp() {
        script = { MockResponse().setResponseCode(503) }
        start(giveUpAfterMs = 600)
        pumpUntil { events.any { it.startsWith("gaveUp") } }
        assertEquals(listOf("reconnecting:HTTP_STATUS", "gaveUp:HTTP_STATUS:true"), events)
        assertTrue(requests.get() > 2)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        pumpUntil { !player.playWhenReady }
        pumpFor(100)
        assertEquals(listOf(true, false), playWhenReadyChanges)
        assertEquals(listOf(false, true), ownPauseResults)
        val after = requests.get()
        pumpFor(400)
        assertEquals(after, requests.get())
    }

    @Test
    fun noReconnectPolicyGivesUpAtOnce() {
        script = { MockResponse().setResponseCode(503) }
        start(giveUpAfterMs = 0)
        pumpUntil { events.isNotEmpty() }
        pumpFor(300)
        assertEquals(listOf("gaveUp:HTTP_STATUS:false"), events)
        assertEquals(1, requests.get())
    }

    @Test
    fun aBriefConnectionBeforeTheBudgetEndsIsNotRecovery() {
        script = { liveStream().setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) }
        start(giveUpAfterMs = 700, stableAfterMs = 5_000)
        pumpUntil { events.any { it.startsWith("gaveUp") } }
        assertTrue(events.none { it == "recovered" })
    }

    @Test
    fun pauseCancelsTheRetriesAndStopsTheLoad() {
        script = { MockResponse().setResponseCode(503) }
        start(giveUpAfterMs = 60_000)
        pumpUntil { events.isNotEmpty() }
        player.playWhenReady = false
        pumpUntil { !controller.reconnecting }
        pumpFor(200)
        val after = requests.get()
        pumpFor(500)
        assertEquals(after, requests.get())
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertEquals(listOf("reconnecting:HTTP_STATUS"), events)
    }

    @Test
    fun sourceChangeCancelsWithoutStoppingThePlayer() {
        script = { MockResponse().setResponseCode(503) }
        start(giveUpAfterMs = 60_000)
        pumpUntil { events.isNotEmpty() }
        controller.cancel(stopPlayer = false)
        assertFalse(controller.reconnecting)
        assertNotNull(player.playbackState)
        val after = requests.get()
        script = { liveStream() }
        pumpFor(300)
        assertEquals(listOf("reconnecting:HTTP_STATUS"), events)
        assertTrue(requests.get() <= after + 1)
    }

    @Test
    fun errorWhilePausedIsSwallowed() {
        script = { MockResponse().setResponseCode(404) }
        start(play = false)
        controller.onPlayerError(PlaybackException("late", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(events.isEmpty())
        assertEquals(RadioPlayerErrorCode.NETWORK, classify(PlaybackException("x", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)).code)
    }
}
