package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ReconnectScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.net.ConnectException

@RunWith(RobolectricTestRunner::class)
class ReconnectLoadErrorPolicyTest {
    private var now = 0L
    private var giveUpAfterMs = 20_000L
    private val policy = ReconnectLoadErrorPolicy(ReconnectScheduler({ now })) { giveUpAfterMs }

    private fun info(error: IOException, errorCount: Int): LoadErrorInfo {
        val spec = DataSpec(Uri.parse("http://example.test/s"))
        return LoadErrorInfo(
            LoadEventInfo(1, spec, spec.uri, emptyMap(), 0, 0, 0),
            MediaLoadData(C.DATA_TYPE_MEDIA),
            error,
            errorCount,
        )
    }

    private fun status(code: Int) = HttpDataSource.InvalidResponseCodeException(
        code, null, null, emptyMap(), DataSpec(Uri.parse("http://example.test/s")), ByteArray(0),
    )

    @Test
    fun retriesNetworkAndServerErrorsWithTheSharedBackoff() {
        val delays = mutableListOf<Long>()
        repeat(4) { attempt ->
            val error = if (attempt % 2 == 0) status(503) else ConnectException("refused")
            delays += policy.getRetryDelayMsFor(info(error, attempt + 1))
            now += delays.last()
        }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), delays)
    }

    @Test
    fun lastDelayIsClampedAndTheNextFailureEndsTheRetries() {
        val delays = generateSequence(1) { it + 1 }
            .map { policy.getRetryDelayMsFor(info(status(503), it)).also { delay -> now += maxOf(delay, 0) } }
            .takeWhile { it != C.TIME_UNSET }
            .toList()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 5_000L), delays)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(status(503), 99)))
        assertNull(policy.lastRetryDelayMs)
    }

    @Test
    fun clientErrorsAreNotRetriedAndDoNotStartTheBudget() {
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(status(404), 1)))
        assertNull(policy.lastRetryDelayMs)
        assertEquals(1_000L, policy.getRetryDelayMsFor(info(status(503), 1)))
    }

    @Test
    fun unrecoverableErrorsAreNotRetried() {
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(ParserException.createForMalformedContainer("bad", null), 1)))
    }

    @Test
    fun noReconnectPolicyDoesNotRetry() {
        giveUpAfterMs = 0
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(info(status(503), 1)))
    }

    @Test
    fun retriesForeverUntilThePolicySaysStop() {
        assertEquals(Int.MAX_VALUE, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
    }
}
