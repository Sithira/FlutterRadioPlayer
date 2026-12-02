package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.test.utils.FakeRenderer
import androidx.media3.test.utils.TestExoPlayerBuilder
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerError
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

private fun silence(seconds: Int): Buffer {
    val rate = 8000
    val data = ByteArray(rate * 2 * seconds)
    return Buffer()
        .writeUtf8("RIFF").writeIntLe(36 + data.size).writeUtf8("WAVE")
        .writeUtf8("fmt ").writeIntLe(16).writeShortLe(1).writeShortLe(1)
        .writeIntLe(rate).writeIntLe(rate * 2).writeShortLe(2).writeShortLe(16)
        .writeUtf8("data").writeIntLe(data.size)
        .write(data)
}

private fun adts(frames: Int): Buffer {
    val frameLength = 100
    val out = Buffer()
    repeat(frames) {
        out.writeByte(0xFF).writeByte(0xF1).writeByte(0x50)
        out.writeByte(0x40 or (frameLength shr 11)).writeByte((frameLength shr 3) and 0xFF)
        out.writeByte(((frameLength and 7) shl 5) or 0x1F).writeByte(0xFC)
        out.write(ByteArray(frameLength - 7))
    }
    return out
}

@UnstableApi
@RunWith(RobolectricTestRunner::class)
class PerItemMediaSourceFactoryTest {
    private val server = MockWebServer()
    private val seen = CopyOnWriteArrayList<RecordedRequest>()
    private val errors = CopyOnWriteArrayList<PlaybackException>()
    private val failures = CopyOnWriteArrayList<RadioPlayerError>()
    private lateinit var player: ExoPlayer
    private lateinit var reconnect: ReconnectController
    private var sources = mapOf<String, RadioSourceInfo>()

    private val host = object : ReconnectController.Host {
        override fun onReconnecting(error: RadioPlayerError) = Unit
        override fun onGaveUp(error: RadioPlayerError, afterRetries: Boolean) {
            failures += error
        }
        override fun onRecovered() = Unit
    }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/redirect") -> MockResponse().setResponseCode(302).setHeader("Location", "/stream")
                    path == "/index.m3u8" -> MockResponse().setBody(
                        "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:0\n" +
                            "#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:0.99,\nseg0.aac\n#EXTINF:0.99,\nseg1.aac\n#EXT-X-ENDLIST\n",
                    ).setHeader("Content-Type", "application/vnd.apple.mpegurl")
                    path.endsWith(".aac") -> MockResponse().setBody(adts(40))
                    else -> MockResponse().setChunkedBody(silence(60), 4096)
                }
            }
        }
        server.start()
        reconnect = ReconnectController(player = { player }, host = host, handler = Handler(Looper.getMainLooper()))
        val factory = PerItemMediaSourceFactory(
            sourceFor = { sources[it] },
            dataSourceFactoryFor = { headers -> trackedDataSourceFactory(RuntimeEnvironment.getApplication(), headers, reconnect) },
        ).setLoadErrorHandlingPolicy(reconnect.loadErrorPolicy)
        player = TestExoPlayerBuilder(RuntimeEnvironment.getApplication())
            .setClock(Clock.DEFAULT)
            .setRenderers(FakeRenderer(C.TRACK_TYPE_AUDIO))
            .setMediaSourceFactory(factory)
            .build()
        player.pauseAtEndOfMediaItems = true
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errors += error
                reconnect.onPlayerError(error)
            }
        })
    }

    @After
    fun tearDown() {
        reconnect.release()
        player.release()
        server.shutdown()
    }

    private fun url(path: String) = server.url(path).toString()

    private fun load(vararg list: RadioSourceInfo, index: Int = 0) {
        val ids = list.mapIndexed { i, source -> "frp-$i" to source }
        sources = ids.toMap()
        player.setMediaItems(ids.map { (id, source) -> MediaItem.Builder().setMediaId(id).setUri(source.url).build() }, index, C.TIME_UNSET)
        player.playWhenReady = true
        player.prepare()
    }

    private fun pumpUntil(limitMs: Long = 20_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + limitMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: requests=${seen.map { it.path }} errors=$errors" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(1)
        }
    }

    private fun pumpFor(ms: Long) {
        val until = System.currentTimeMillis() + ms
        pumpUntil(ms + 5_000) { System.currentTimeMillis() >= until }
    }

    private fun source(path: String, vararg headers: Pair<String, String>) = RadioSourceInfo(url(path), headers = headers.toMap())

    private fun headerOf(path: String, name: String): List<String?> = seen.filter { it.path == path }.map { it.getHeader(name) }

    @Test
    fun sendsTheSourceHeadersOnTheStreamRequest() {
        load(source("/a", "X-Token" to "one", "User-Agent" to "Custom/1.0", "Cookie" to "sid=1"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        assertEquals(listOf<String?>("one"), headerOf("/a", "X-Token").distinct())
        assertEquals(listOf<String?>("Custom/1.0"), headerOf("/a", "User-Agent").distinct())
        assertEquals(listOf<String?>("sid=1"), headerOf("/a", "Cookie").distinct())
    }

    @Test
    fun twoSourcesWithTheSameUrlKeepTheirOwnHeaders() {
        load(source("/same", "X-Token" to "first"), source("/same", "X-Token" to "second"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        player.seekToDefaultPosition(1)
        pumpUntil { player.currentMediaItemIndex == 1 && player.playbackState == Player.STATE_READY && seen.size >= 2 }
        assertEquals(listOf<String?>("first", "second"), headerOf("/same", "X-Token").distinct())
        assertEquals(setOf("first", "second"), headerOf("/same", "X-Token").toSet())
    }

    @Test
    fun aSourceWithoutHeadersSendsNoneOfAnotherSourcesHeaders() {
        load(source("/a", "X-Token" to "one"), source("/b"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        player.seekToDefaultPosition(1)
        pumpUntil { seen.any { it.path == "/b" } }
        assertEquals(listOf<String?>(null), headerOf("/b", "X-Token").distinct())
    }

    @Test
    fun headersFollowRedirects() {
        load(source("/redirect", "X-Token" to "kept"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        assertEquals(listOf<String?>("kept"), headerOf("/redirect", "X-Token").distinct())
        assertEquals(listOf<String?>("kept"), headerOf("/stream", "X-Token").distinct())
    }

    @Test
    fun hlsPlaylistAndSegmentRequestsCarryTheHeaders() {
        load(source("/index.m3u8", "X-Token" to "hls"))
        pumpUntil { seen.count { it.path!!.endsWith(".aac") } >= 1 }
        assertTrue(seen.any { it.path == "/index.m3u8" })
        assertEquals(listOf<String?>("hls"), seen.map { it.getHeader("X-Token") }.distinct())
    }

    @Test
    fun reloadingAnItemResendsItsHeaders() {
        load(source("/a", "X-Token" to "one"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        reloadPlayer(player)
        pumpUntil { seen.size >= 2 }
        assertEquals(listOf<String?>("one"), headerOf("/a", "X-Token").distinct())
    }

    @Test
    fun aLiveStreamIsNotFiniteThroughTheHeaderChain() {
        load(source("/a", "X-Token" to "one"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        assertFalse(reconnect.isFinite())
    }

    @Test
    fun aFiniteFileKeepsItsLengthThroughTheHeaderChain() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setBody(silence(1))
        }
        load(source("/file", "X-Token" to "one"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        assertTrue(reconnect.isFinite())
    }

    @Test
    fun anInvalidUrlFailsAsInvalidSourceWithoutAnyRequest() {
        load(RadioSourceInfo("not a url"))
        pumpUntil { failures.isNotEmpty() }
        pumpFor(300)
        assertEquals(RadioPlayerErrorCode.INVALID_SOURCE, failures.single().code)
        assertEquals(0, seen.size)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertFalse(player.playWhenReady)
    }

    @Test
    fun aValidSourceStillPlaysAfterAnInvalidOne() {
        load(RadioSourceInfo("ftp://example.test/s"), source("/ok", "X-Token" to "two"))
        pumpUntil { failures.isNotEmpty() }
        player.seekToDefaultPosition(1)
        player.playWhenReady = true
        player.prepare()
        pumpUntil { player.playbackState == Player.STATE_READY }
        assertEquals(1, failures.size)
        assertEquals(listOf<String?>("two"), headerOf("/ok", "X-Token").distinct())
    }

    @Test
    fun playingAValidSourceNextToAnInvalidOneDoesNotFail() {
        load(source("/ok"), RadioSourceInfo("not a url"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        pumpFor(500)
        assertTrue(failures.isEmpty())
        assertTrue(errors.isEmpty())
        assertEquals(Player.STATE_READY, player.playbackState)
    }

    @Test
    fun anInvalidSourceAfterAFiniteOneDoesNotFailThePlayingItem() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setBody(silence(3))
        }
        load(source("/file"), RadioSourceInfo("not a url"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        pumpFor(1_500)
        assertTrue("$errors", errors.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test
    fun movingToAnInvalidSourceWhilePlayingFailsAsInvalidSource() {
        load(source("/ok"), RadioSourceInfo("not a url"))
        pumpUntil { player.playbackState == Player.STATE_READY }
        player.seekToDefaultPosition(1)
        pumpUntil { failures.isNotEmpty() }
        assertEquals(RadioPlayerErrorCode.INVALID_SOURCE, failures.single().code)
        assertEquals(1, player.currentMediaItemIndex)
    }

    @Test
    fun forwardsThePolicyTheProviderAndTheSupportedTypes() {
        val delegates = mutableListOf<RecordingFactory>()
        val factory = PerItemMediaSourceFactory(
            sourceFor = { RadioSourceInfo("https://example.test/s") },
            dataSourceFactoryFor = { DataSource.Factory { throw AssertionError("no data source expected") } },
            delegateFor = { RecordingFactory().also(delegates::add) },
        )
        val policy = DefaultLoadErrorHandlingPolicy()
        val provider = DrmSessionManagerProvider { throw AssertionError() }
        factory.setLoadErrorHandlingPolicy(policy).setDrmSessionManagerProvider(provider)

        factory.createMediaSource(MediaItem.Builder().setMediaId("x").setUri("https://example.test/s").build())

        assertSame(policy, delegates.last().policy)
        assertSame(provider, delegates.last().provider)
        assertArrayEquals(intArrayOf(C.CONTENT_TYPE_OTHER), factory.supportedTypes)
    }

    @Test
    fun anItemUnknownToTheLookupFallsBackToItsOwnUri() {
        val created = mutableListOf<Map<String, String>>()
        val factory = PerItemMediaSourceFactory(
            sourceFor = { null },
            dataSourceFactoryFor = { headers ->
                created += headers
                DataSource.Factory { throw AssertionError() }
            },
            delegateFor = { RecordingFactory() },
        )
        factory.createMediaSource(MediaItem.Builder().setMediaId("x").setUri("https://example.test/s").build())
        assertEquals(listOf(emptyMap<String, String>()), created)
        factory.createMediaSource(MediaItem.Builder().setMediaId("y").setUri("not a url").build())
        assertEquals(1, created.size)
    }

    private class RecordingFactory : MediaSource.Factory {
        var policy: LoadErrorHandlingPolicy? = null
        var provider: DrmSessionManagerProvider? = null

        override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
            provider = drmSessionManagerProvider
            return this
        }

        override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
            policy = loadErrorHandlingPolicy
            return this
        }

        override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER)

        override fun createMediaSource(mediaItem: MediaItem): MediaSource = androidx.media3.test.utils.FakeMediaSource()
    }
}
