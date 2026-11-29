package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

internal const val LIVE_RESUME_AFTER_MS = 30_000L

internal class PauseClock(
    private val clockMs: () -> Long,
    private val thresholdMs: Long = LIVE_RESUME_AFTER_MS,
) {
    private var pausedAtMs: Long? = null

    /** Keeps the earliest pause: a second cause while already paused does not restart the clock. */
    fun paused() {
        if (pausedAtMs == null) pausedAtMs = clockMs()
    }

    fun resumed() {
        pausedAtMs = null
    }

    fun reloaded() {
        if (pausedAtMs != null) pausedAtMs = clockMs()
    }

    fun isPaused(): Boolean = pausedAtMs != null

    fun isStale(): Boolean = pausedAtMs?.let { clockMs() - it > thresholdMs } ?: false
}
