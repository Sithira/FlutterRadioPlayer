package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import androidx.media3.test.utils.TestExoPlayerBuilder
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RadioSessionCallbackTest {
    private val calls = mutableListOf<String>()
    private val host = object : RadioSessionCallback.Host {
        override fun setSources(args: Bundle): SessionResult {
            calls += "setSources"
            return SessionResult(SessionResult.RESULT_SUCCESS)
        }

        override fun setOptions(args: Bundle): SessionResult {
            calls += "setOptions"
            return SessionResult(SessionResult.RESULT_SUCCESS)
        }

        override fun stateBundle(): Bundle = Bundle.EMPTY
    }
    private val own = RuntimeEnvironment.getApplication().packageName
    private lateinit var session: MediaSession
    private lateinit var callback: RadioSessionCallback
    private lateinit var carCallback: RadioSessionCallback

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        val service = Robolectric.setupService(PlaybackServiceStub::class.java)
        callback = RadioSessionCallback(own, 1000, false, host)
        carCallback = RadioSessionCallback(own, 1000, true, host)
        session = MediaLibrarySession.Builder(service, TestExoPlayerBuilder(context).build(), callback).build()
    }

    @After
    fun tearDown() {
        session.player.release()
        session.release()
    }

    private fun controller(
        packageName: String,
        uid: Int,
        trusted: Boolean = false,
        verified: Boolean = true,
        hints: Bundle = Bundle.EMPTY,
        version: Int = 0,
    ): ControllerInfo = ControllerInfo.createTestOnlyControllerInfo(packageName, 1, uid, version, 0, trusted, hints, verified)

    private fun notificationController(): ControllerInfo = controller(
        own,
        1000,
        hints = Bundle().apply { putBoolean("androidx.media3.session.MediaNotificationManager", true) },
        version = 1,
    )

    private fun connect(cb: RadioSessionCallback, info: ControllerInfo) = cb.onConnectAsync(session, info).get()

    private fun SessionCommands.hasCustom() =
        contains(SessionCommand(Wire.SET_SOURCES, Bundle.EMPTY)) || contains(SessionCommand(Wire.SET_OPTIONS, Bundle.EMPTY))

    private val gearhead = "com.google.android.projection.gearhead"
    private val carUi = "com.android.car.media"

    @Test
    fun ownEngineGetsPlayerAndCustomCommands() {
        val result = connect(callback, controller(own, 1000))
        assertTrue(result.isAccepted)
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertTrue(result.availableSessionCommands.contains(SessionCommand(Wire.SET_SOURCES, Bundle.EMPTY)))
        assertTrue(result.availableSessionCommands.contains(SessionCommand(Wire.SET_OPTIONS, Bundle.EMPTY)))
    }

    @Test
    fun mediaNotificationControllerGetsPlayerCommandsButNoCustomCommands() {
        val info = notificationController()
        assertTrue(session.isMediaNotificationController(info))
        val result = connect(callback, info)
        assertTrue(result.isAccepted)
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(result.availableSessionCommands.hasCustom())
        val rejected = callback.onCustomCommand(session, info, SessionCommand(Wire.SET_SOURCES, Bundle.EMPTY), Bundle.EMPTY).get()
        assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED, rejected.resultCode)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun claimingTheNotificationControllerFromAnotherUidGetsNothingExtra() {
        val hints = Bundle().apply { putBoolean("androidx.media3.session.MediaNotificationManager", true) }
        val result = connect(callback, controller(own, 2000, hints = hints, version = 1, verified = false))
        assertFalse(result.availableSessionCommands.hasCustom())
        assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
    }

    @Test
    fun otherAppsNeverGetCustomCommandsOrPlayback() {
        val others = listOf(controller("other.app", 2000), controller(own, 2000), controller("other.app", 1000))
        for (other in others) {
            val result = connect(callback, other)
            assertFalse(result.availableSessionCommands.hasCustom())
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_SET_MEDIA_ITEM))
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        }
    }

    @Test
    fun carControllersAreReadOnlyWithoutTheOptIn() {
        for (pkg in listOf(gearhead, carUi)) {
            val result = connect(callback, controller(pkg, 3000))
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
            assertFalse(result.availableSessionCommands.hasCustom())
        }
    }

    @Test
    fun carControllersWithTheOptInGetFixedPlayerCommandsAndBrowseOnly() {
        for (pkg in listOf(gearhead, carUi)) {
            val result = connect(carCallback, controller(pkg, 3000))
            assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
            assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_SET_MEDIA_ITEM))
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
            assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_RELEASE))
            assertTrue(result.availableSessionCommands.contains(SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN))
            assertFalse(result.availableSessionCommands.hasCustom())
        }
    }

    @Test
    fun theOptInDoesNotWidenOtherApps() {
        val result = connect(carCallback, controller("other.app", 2000))
        assertFalse(result.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(result.availableSessionCommands.hasCustom())
    }

    @Test
    fun customCommandsFromOtherAppsAndCarsAreRejected() {
        val callers = listOf(controller("other.app", 2000), controller(gearhead, 3000), controller(own, 2000))
        for (caller in callers) {
            val result = carCallback.onCustomCommand(
                session,
                caller,
                SessionCommand(Wire.SET_SOURCES, Bundle.EMPTY),
                Bundle.EMPTY,
            ).get()
            assertEquals(SessionResult.RESULT_ERROR_PERMISSION_DENIED, result.resultCode)
        }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun customCommandsFromOwnEngineReachTheService() {
        val own = controller(own, 1000)
        callback.onCustomCommand(session, own, SessionCommand(Wire.SET_SOURCES, Bundle.EMPTY), Bundle.EMPTY).get()
        callback.onCustomCommand(session, own, SessionCommand(Wire.SET_OPTIONS, Bundle.EMPTY), Bundle.EMPTY).get()
        val unknown = callback.onCustomCommand(session, own, SessionCommand("x", Bundle.EMPTY), Bundle.EMPTY).get()
        assertEquals(listOf("setSources", "setOptions"), calls)
        assertEquals(SessionResult.RESULT_ERROR_NOT_SUPPORTED, unknown.resultCode)
    }

    @Test
    fun mediaItemsCannotBeAddedByAnyone() {
        val item = MediaItem.Builder().setMediaId("x").setUri("https://evil.example/s").build()
        for (caller in listOf(controller(own, 1000), controller(gearhead, 3000), controller("other.app", 2000))) {
            assertTrue(carCallback.onAddMediaItems(session, caller, listOf(item)).isFailed())
        }
    }

    @Test
    fun resumptionWithNothingToResumeIsEmptyAndNeverFails() {
        for (isForPlayback in listOf(true, false)) {
            val result = carCallback.onPlaybackResumption(session, controller("other.app", 2000), isForPlayback).get()
            assertTrue(result.mediaItems.isEmpty())
        }
    }

    @Test
    fun onlyEnginesReceiveTheSessionExtras() {
        assertTrue(callback.isEngine(session, controller(own, 1000)))
        assertFalse(callback.isEngine(session, notificationController()))
        assertFalse(callback.isEngine(session, controller(own, 2000)))
        assertFalse(callback.isEngine(session, controller(gearhead, 3000)))
    }

    private fun ListenableFuture<*>.isFailed(): Boolean = try {
        get()
        false
    } catch (_: java.util.concurrent.ExecutionException) {
        true
    }
}

class PlaybackServiceStub : android.app.Service() {
    override fun onBind(intent: android.content.Intent?) = null
}
