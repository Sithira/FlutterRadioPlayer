package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Clock
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.test.utils.FakeRenderer
import androidx.media3.test.utils.TestExoPlayerBuilder
import java.time.Duration
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ReconnectScheduler
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

private fun cases(section: String): List<JSONObject> {
    val text = PlaybackErrorClassifierTest::class.java.classLoader!!.getResource("error_cases.json")!!.readText()
    val array: JSONArray = JSONObject(text).getJSONArray(section)
    return (0 until array.length()).map(array::getJSONObject)
}

private fun errorCode(name: String): Int = PlaybackException::class.java.getField(name).getInt(null)

private fun codeNamed(name: String): RadioPlayerErrorCode =
    RadioPlayerErrorCode.valueOf(name.replace(Regex("([A-Z])"), "_$1").uppercase())

@RunWith(RobolectricTestRunner::class)
class PlaybackErrorClassifierTest {

    private fun synthetic(case: JSONObject): PlaybackException {
        val cause: Throwable? = when {
            case.has("httpStatus") -> HttpDataSource.InvalidResponseCodeException(
                case.getInt("httpStatus"), null, null, emptyMap(), DataSpec(Uri.parse("http://example.test/s")), ByteArray(0),
            )
            case.optBoolean("stuck") -> StuckPlayerException(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING, 600_000)
            else -> null
        }
        return PlaybackException(case.getString("name"), cause, errorCode(case.getString("errorCode")))
    }

    @Test
    fun syntheticCasesFromTheSharedTable() {
        val mismatches = cases("android").mapNotNull { case ->
            val result = classify(synthetic(case))
            val expected = codeNamed(case.getString("expectedCode")) to case.getBoolean("retryable")
            val actual = result.code to result.retryable
            if (actual == expected) null else "${case.getString("name")}: expected $expected but was $actual"
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    @Test
    fun httpStatusIsReadFromTheCause() {
        val case = cases("android").first { it.getString("name") == "http 503" }
        assertEquals(503, classify(synthetic(case)).httpStatus)
    }

    @Test
    fun realExceptionsFromALocalServerFollowTheSharedTable() {
        val closedPort = MockWebServer().let { it.start(); it.port.also { _ -> it.shutdown() } }
        val mismatches = cases("androidReal").mapNotNull { case ->
            val scenario = case.getString("scenario")
            val error = realError(scenario, closedPort)
            val result = classify(error)
            val expected = Triple(case.getString("errorCode"), codeNamed(case.getString("expectedCode")), case.getBoolean("retryable"))
            val actual = Triple(error.errorCodeName, result.code, result.retryable)
            val statusOk = !case.has("httpStatus") || case.getInt("httpStatus") == result.httpStatus
            if (actual == expected && statusOk) null else "$scenario: expected $expected but was $actual status=${result.httpStatus}"
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun realError(scenario: String, closedPort: Int): PlaybackException {
        val server = MockWebServer()
        val response = when (scenario) {
            "http-404" -> MockResponse().setResponseCode(404)
            "http-403" -> MockResponse().setResponseCode(403)
            "http-503" -> MockResponse().setResponseCode(503)
            "read-timeout" -> MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            "html-body" -> MockResponse().setBody("<html></html>").setHeader("Content-Type", "text/html")
            else -> null
        }
        response?.let(server::enqueue)
        server.start()
        val url = if (scenario == "connection-refused") "http://127.0.0.1:$closedPort/s" else server.url("/s").toString()
        val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(2_000).setReadTimeoutMs(300)
        val policy = ReconnectLoadErrorPolicy(ReconnectScheduler({ 0L })) { 0L }
        val source = ProgressiveMediaSource.Factory(http, DefaultExtractorsFactory())
            .setLoadErrorHandlingPolicy(policy)
            .createMediaSource(MediaItem.fromUri(url))
        val player: ExoPlayer = TestExoPlayerBuilder(RuntimeEnvironment.getApplication())
            .setClock(Clock.DEFAULT)
            .setRenderers(FakeRenderer(C.TRACK_TYPE_AUDIO))
            .build()
        var error: PlaybackException? = null
        player.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e
            }
        })
        try {
            player.setMediaSource(source)
            player.prepare()
            val deadline = System.currentTimeMillis() + 30_000
            while (error == null) {
                check(System.currentTimeMillis() < deadline) { "$scenario: no player error" }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
                Thread.sleep(1)
            }
            return error!!
        } finally {
            player.release()
            server.shutdown()
        }
    }

    @Test
    fun anInvalidSourceIsFatalAndNotRetried() {
        val error = androidx.media3.exoplayer.ExoPlaybackException.createForSource(InvalidSourceException(), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        val classification = classify(error)
        assertEquals(RadioPlayerErrorCode.INVALID_SOURCE, classification.code)
        assertTrue(!classification.retryable)
    }
}
