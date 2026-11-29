package me.sithiramunasinghe.flutter.flutter_radio_player.core

import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ReconnectScheduler

internal class ReconnectLoadErrorPolicy(
    private val scheduler: ReconnectScheduler,
    private val giveUpAfterMs: () -> Long,
) : DefaultLoadErrorHandlingPolicy() {

    @Volatile
    var lastRetryDelayMs: Long? = null
        private set

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = httpStatusOf(loadErrorInfo.exception)
        val retryable = super.getRetryDelayMsFor(loadErrorInfo) != C.TIME_UNSET && (status == null || status !in 400..499)
        val delay = if (retryable) scheduler.nextDelayMs(giveUpAfterMs()) else null
        lastRetryDelayMs = delay
        return delay ?: C.TIME_UNSET
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE
}
