package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PauseClockTest {
    private var now = 1_000L
    private val clock = PauseClock({ now })

    @Test
    fun thresholdIsThirtySeconds() = assertEquals(30_000L, LIVE_RESUME_AFTER_MS)

    @Test
    fun neverPausedIsNeverStale() {
        now += 10 * 60_000
        assertFalse(clock.isPaused())
        assertFalse(clock.isStale())
    }

    @Test
    fun exactlyThirtySecondsIsNotStaleAndOneMillisecondMoreIs() {
        clock.paused()
        now += 30_000
        assertFalse(clock.isStale())
        now += 1
        assertTrue(clock.isStale())
    }

    @Test
    fun aSecondPauseCauseKeepsTheEarliestStart() {
        clock.paused()
        now += 20_000
        clock.paused()
        now += 11_000
        assertTrue(clock.isStale())
    }

    @Test
    fun resumingClearsThePause() {
        clock.paused()
        now += 60_000
        clock.resumed()
        assertFalse(clock.isPaused())
        assertFalse(clock.isStale())
    }

    @Test
    fun aFreshLoadWhilePausedRestartsTheClock() {
        clock.paused()
        now += 40_000
        clock.reloaded()
        assertTrue(clock.isPaused())
        assertFalse(clock.isStale())
        now += 31_000
        assertTrue(clock.isStale())
    }

    @Test
    fun aFreshLoadWhilePlayingDoesNotStartAPause() {
        clock.reloaded()
        assertFalse(clock.isPaused())
    }

    @Test
    fun theClockRunsAgainAfterAResume() {
        clock.paused()
        now += 40_000
        clock.resumed()
        clock.paused()
        now += 5_000
        assertFalse(clock.isStale())
    }
}
