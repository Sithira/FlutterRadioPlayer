package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReconnectSchedulerTest {
    private var now = 0L
    private val scheduler = ReconnectScheduler({ now })

    private fun delaysUntilGiveUp(giveUpAfterMs: Long): List<Long> {
        val delays = mutableListOf<Long>()
        while (true) {
            val delay = scheduler.nextDelayMs(giveUpAfterMs) ?: return delays
            delays += delay
            now += delay
        }
    }

    @Test
    fun backoffDoublesFromOneSecondAndCapsAtThirty() {
        val delays = delaysUntilGiveUp(giveUpAfterMs = 10 * 60_000)
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), delays.take(7))
    }

    @Test
    fun lastDelayIsClampedToWhatRemainsOfTheBudget() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 5_000L), delaysUntilGiveUp(giveUpAfterMs = 20_000))
    }

    @Test
    fun budgetIsMeasuredFromTheFirstFailureNotFromTheLastRetry() {
        scheduler.nextDelayMs(10_000)
        now += 9_999
        assertEquals(1L, scheduler.nextDelayMs(10_000))
        now += 1
        assertNull(scheduler.nextDelayMs(10_000))
    }

    @Test
    fun budgetIsCappedAtNineMinutes() {
        val total = delaysUntilGiveUp(giveUpAfterMs = 30 * 60_000).sum()
        assertEquals(MAX_RECONNECT_BUDGET_MS, total)
    }

    @Test
    fun zeroBudgetGivesUpAtOnce() {
        assertNull(scheduler.nextDelayMs(0))
    }

    @Test
    fun staysExhaustedUntilReset() {
        delaysUntilGiveUp(5_000)
        assertNull(scheduler.nextDelayMs(5_000))
        scheduler.reset()
        assertEquals(1_000L, scheduler.nextDelayMs(5_000))
    }

    @Test
    fun resetRestartsTheBackoff() {
        scheduler.nextDelayMs(60_000)
        scheduler.nextDelayMs(60_000)
        scheduler.reset()
        assertEquals(1_000L, scheduler.nextDelayMs(60_000))
    }

    @Test
    fun connectionIsStableOnlyAfterTheStableWindowWithoutAnotherFailure() {
        scheduler.nextDelayMs(60_000)
        scheduler.connected()
        assertTrue(scheduler.hasConnected())
        now += 2_999
        assertFalse(scheduler.isStable())
        now += 1
        assertTrue(scheduler.isStable())
        scheduler.nextDelayMs(60_000)
        assertFalse(scheduler.hasConnected())
        assertFalse(scheduler.isStable())
    }

    @Test
    fun connectionWithoutALossIsIgnored() {
        scheduler.connected()
        assertFalse(scheduler.hasConnected())
    }
}
