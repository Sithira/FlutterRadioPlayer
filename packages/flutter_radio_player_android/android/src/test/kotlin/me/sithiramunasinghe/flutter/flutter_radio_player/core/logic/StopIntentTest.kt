package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StopIntentTest {
    private val intent = StopIntent()

    @Test
    fun anIdlePausedPlayerWithoutAStopRequestKeepsItsNotification() {
        assertFalse(intent.removesNotification(idle = true, playWhenReady = false))
    }

    @Test
    fun aRequestedStopOfAnIdlePausedPlayerRemovesIt() {
        intent.request()
        assertTrue(intent.removesNotification(idle = true, playWhenReady = false))
    }

    @Test
    fun aRequestedStopDoesNotRemoveItOnceThePlayerIsPlayingOrPreparedAgain() {
        intent.request()
        assertFalse(intent.removesNotification(idle = true, playWhenReady = true))
        assertFalse(intent.removesNotification(idle = false, playWhenReady = false))
    }

    @Test
    fun clearingTheRequestKeepsTheNotification() {
        intent.request()
        intent.clear()
        assertFalse(intent.removesNotification(idle = true, playWhenReady = false))
    }
}
