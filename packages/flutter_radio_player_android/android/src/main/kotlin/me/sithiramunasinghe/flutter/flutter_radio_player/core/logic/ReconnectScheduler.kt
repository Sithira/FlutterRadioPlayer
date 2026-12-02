package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

internal const val MAX_RECONNECT_BUDGET_MS = 9 * 60_000L

internal class ReconnectScheduler(
    private val clockMs: () -> Long,
    private val initialDelayMs: Long = 1_000,
    private val maxDelayMs: Long = 30_000,
    private val stableAfterMs: Long = 3_000,
) {
    private var lostAtMs: Long? = null
    private var connectedAtMs: Long? = null
    private var attempts = 0

    @Synchronized
    fun nextDelayMs(giveUpAfterMs: Long): Long? {
        val now = clockMs()
        val lostAt = lostAtMs ?: now.also { lostAtMs = it }
        connectedAtMs = null
        val remaining = minOf(giveUpAfterMs, MAX_RECONNECT_BUDGET_MS) - (now - lostAt)
        if (remaining <= 0) return null
        return minOf(backoffMs(attempts++), remaining)
    }

    @Synchronized
    fun connected(): Boolean {
        if (lostAtMs == null || connectedAtMs != null) return false
        connectedAtMs = clockMs()
        return true
    }

    @Synchronized
    fun hasConnected(): Boolean = connectedAtMs != null

    @Synchronized
    fun isStable(): Boolean = connectedAtMs?.let { clockMs() - it >= stableAfterMs } ?: false

    @Synchronized
    fun reset() {
        lostAtMs = null
        connectedAtMs = null
        attempts = 0
    }

    private fun backoffMs(attempt: Int): Long =
        if (attempt >= Long.SIZE_BITS - 2) maxDelayMs else minOf(initialDelayMs shl attempt, maxDelayMs)
}
