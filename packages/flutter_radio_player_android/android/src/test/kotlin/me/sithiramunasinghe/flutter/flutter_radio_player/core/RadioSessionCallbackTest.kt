package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import androidx.media3.test.utils.TestExoPlayerBuilder
import com.google.common.util.concurrent.ListenableFuture
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer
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

        override fun entries(): List<Entry> = entries

        override fun queue(): List<MediaItem> = entries.map { MediaItem.Builder().setMediaId(it.mediaId).setUri(it.source.url).build() }

        override fun currentIndex(): Int = 1

        override fun restored(): RestoredPlayer? = restored

        override fun publishArtwork(sources: List<RadioSourceInfo>) {
            calls += "publishArtwork(${sources.size})"
        }

        override fun adopt(sources: List<RadioSourceInfo>): List<MediaItem> {
            calls += "adopt(${sources.size})"
            return sources.mapIndexed { i, source -> MediaItem.Builder().setMediaId("frp-$i").setUri(source.url).build() }
        }
    }
    private var restored: RestoredPlayer? = null
    private var entries: List<Entry> = listOf(
        Entry("frp-0", RadioSourceInfo(url = "https://secret.example/a?token=s3cret", id = "a", title = "Alpha", headers = mapOf("Authorization" to "Bearer s3cret"))),
        Entry("frp-1", RadioSourceInfo(url = "https://secret.example/b", id = "b", title = "Beta")),
        Entry("frp-2", RadioSourceInfo(url = "https://secret.example/a2", id = "a", title = "Alpha again")),
    )
    private val tree = BrowseTree("App", "Stations", "App") { null }
    private val own = RuntimeEnvironment.getApplication().packageName
    private lateinit var session: MediaLibrarySession
    private lateinit var callback: RadioSessionCallback
    private lateinit var carCallback: RadioSessionCallback

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        val service = Robolectric.setupService(PlaybackServiceStub::class.java)
        callback = RadioSessionCallback(own, 1000, false, host, tree)
        carCallback = RadioSessionCallback(own, 1000, true, host, tree)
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
            assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_SET_MEDIA_ITEM))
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

    private val trusted get() = listOf(controller(own, 1000))
    private val untrusted get() = listOf(
        controller("other.app", 2000),
        controller(own, 2000),
        notificationController(),
    )

    private fun <T> ListenableFuture<LibraryResult<T>>.code() = get().resultCode

    @Test
    fun onlyEnginesAndOptedInCarsBrowse() {
        val params = null
        for (caller in trusted + controller(gearhead, 3000) + controller(carUi, 3000)) {
            val cb = if (caller.packageName == own) callback else carCallback
            assertEquals(LibraryResult.RESULT_SUCCESS, cb.onGetLibraryRoot(session, caller, params).code())
            assertEquals(LibraryResult.RESULT_SUCCESS, cb.onGetChildren(session, caller, BrowseTree.STATIONS_ID, 0, 50, params).code())
            assertEquals(LibraryResult.RESULT_SUCCESS, cb.onGetItem(session, caller, "a").code())
            assertEquals(LibraryResult.RESULT_SUCCESS, cb.onSubscribe(session, caller, BrowseTree.STATIONS_ID, params).code())
        }
        val denied = untrusted + controller(gearhead, 3000) + controller(carUi, 3000)
        for (caller in denied) {
            val cb = if (caller.packageName == own || caller.packageName == "other.app") carCallback else callback
            assertEquals(LibraryResult.RESULT_ERROR_PERMISSION_DENIED, cb.onGetLibraryRoot(session, caller, params).code())
            assertEquals(LibraryResult.RESULT_ERROR_PERMISSION_DENIED, cb.onGetChildren(session, caller, BrowseTree.STATIONS_ID, 0, 50, params).code())
            assertEquals(LibraryResult.RESULT_ERROR_PERMISSION_DENIED, cb.onGetItem(session, caller, "a").code())
            assertEquals(LibraryResult.RESULT_ERROR_PERMISSION_DENIED, cb.onSubscribe(session, caller, BrowseTree.STATIONS_ID, params).code())
        }
    }

    @Test
    fun browseItemsNeverCarryUrlsOrHeaders() {
        val items = callback.onGetChildren(session, controller(own, 1000), BrowseTree.STATIONS_ID, 0, 50, null).get().value!!
        assertEquals(listOf("a", "b"), items.map { it.mediaId })
        assertEquals(listOf("Alpha", "Beta"), items.map { it.mediaMetadata.title.toString() })
        for (item in items) {
            assertEquals(null, item.localConfiguration)
            assertEquals(null, item.mediaMetadata.extras)
            assertFalse(item.toBundle().toString().contains("secret"))
            assertFalse(item.toBundle().toString().contains("Bearer"))
        }
    }

    @Test
    fun theTreeIsEmptyWithoutSources() {
        entries = emptyList()
        val caller = controller(own, 1000)
        assertTrue(callback.onGetChildren(session, caller, BrowseTree.ROOT_ID, 0, 50, null).get().value!!.isEmpty())
        assertTrue(callback.onGetChildren(session, caller, BrowseTree.STATIONS_ID, 0, 50, null).get().value!!.isEmpty())
    }

    @Test
    fun unknownParentsAndBadPagesAreErrors() {
        val caller = controller(own, 1000)
        assertEquals(LibraryResult.RESULT_ERROR_BAD_VALUE, callback.onGetChildren(session, caller, "nope", 0, 50, null).code())
        assertEquals(LibraryResult.RESULT_ERROR_BAD_VALUE, callback.onGetChildren(session, caller, BrowseTree.STATIONS_ID, -1, 50, null).code())
        assertEquals(LibraryResult.RESULT_ERROR_BAD_VALUE, callback.onGetItem(session, caller, "nope").code())
        assertEquals(1, callback.onGetChildren(session, caller, BrowseTree.STATIONS_ID, 1, 1, null).get().value!!.size)
        assertTrue(callback.onGetChildren(session, caller, BrowseTree.STATIONS_ID, 9, 50, null).get().value!!.isEmpty())
    }

    @Test
    fun aTapResolvesTheMediaIdToTheFirstMatchingSourceAndReturnsTheFullQueue() {
        for ((id, index) in listOf("a" to 0, "b" to 1)) {
            val tap = MediaItem.Builder().setMediaId(id).build()
            val result = callback.onSetMediaItems(session, controller(own, 1000), listOf(tap), C.INDEX_UNSET, C.TIME_UNSET).get()
            assertEquals(index, result.startIndex)
            assertEquals(listOf("frp-0", "frp-1", "frp-2"), result.mediaItems.map { it.mediaId })
        }
        val car = carCallback.onSetMediaItems(session, controller(gearhead, 3000), listOf(MediaItem.Builder().setMediaId("b").build()), 0, 0).get()
        assertEquals(1, car.startIndex)
    }

    @Test
    fun aCallerSuppliedUriOrSearchNeverPlays() {
        val evil = MediaItem.Builder().setMediaId("x").setUri("https://evil.example/s").build()
        val knownWithEvilUri = MediaItem.Builder().setMediaId("b").setUri("https://evil.example/s").build()
        val search = MediaItem.Builder()
            .setMediaId("")
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder().setMediaUri(android.net.Uri.parse("https://evil.example/s")).setSearchQuery("rock").build(),
            )
            .build()
        for (caller in listOf(controller(own, 1000), controller(gearhead, 3000))) {
            assertTrue(carCallback.onSetMediaItems(session, caller, listOf(evil), 0, 0).isFailed())
            assertTrue(carCallback.onSetMediaItems(session, caller, listOf(search), 0, 0).isFailed())
            assertTrue(carCallback.onSetMediaItems(session, caller, emptyList(), 0, 0).isFailed())
            val result = carCallback.onSetMediaItems(session, caller, listOf(knownWithEvilUri), 0, 0).get()
            assertTrue(result.mediaItems.none { it.localConfiguration?.uri.toString().contains("evil") })
        }
    }

    @Test
    fun untrustedCallersCannotSetMediaItems() {
        val tap = MediaItem.Builder().setMediaId("a").build()
        for (caller in untrusted) assertTrue(carCallback.onSetMediaItems(session, caller, listOf(tap), 0, 0).isFailed())
        assertTrue(callback.onSetMediaItems(session, controller(gearhead, 3000), listOf(tap), 0, 0).isFailed())
    }

    @Test
    fun mediaItemsCannotBeAddedByAnyone() {
        val item = MediaItem.Builder().setMediaId("a").build()
        for (caller in trusted + untrusted) {
            assertTrue(carCallback.onAddMediaItems(session, caller, listOf(item)).isFailed())
        }
    }

    private val saved = RestoredPlayer(
        listOf(
            RadioSourceInfo(url = "https://secret.example/x?token=s3cret", id = "x", title = "Xray", artwork = "https://art.example/x.png", headers = mapOf("Authorization" to "Bearer s3cret")),
            RadioSourceInfo(url = "https://secret.example/y", id = "y", title = "Yankee"),
        ),
        1,
    )

    @Test
    fun resumptionForPlaybackAdoptsTheRestoredListForAnyController() {
        restored = saved
        entries = emptyList()
        for (caller in listOf(controller("other.app", 2000), notificationController(), controller(own, 1000))) {
            calls.clear()
            val result = callback.onPlaybackResumption(session, caller, true).get()
            assertEquals(listOf("adopt(2)"), calls)
            assertEquals(listOf("frp-0", "frp-1"), result.mediaItems.map { it.mediaId })
            assertEquals(1, result.startIndex)
        }
    }

    @Test
    fun resumptionNotForPlaybackOnlyDescribesTheListWithoutArtworkOrUrls() {
        restored = saved
        entries = emptyList()
        val result = callback.onPlaybackResumption(session, notificationController(), false).get()
        assertTrue(calls.isEmpty())
        assertEquals(listOf("x", "y"), result.mediaItems.map { it.mediaId })
        assertEquals(1, result.startIndex)
        for (item in result.mediaItems) {
            assertEquals(null, item.mediaMetadata.artworkUri)
            assertEquals(null, item.localConfiguration)
            assertFalse(item.toBundle().toString().contains("secret"))
        }
    }

    @Test
    fun resumptionNotForPlaybackWithALiveListKeepsItAndTheCurrentIndex() {
        restored = saved
        val result = callback.onPlaybackResumption(session, notificationController(), false).get()
        assertTrue(calls.isEmpty())
        assertEquals(listOf("a", "b", "a"), result.mediaItems.map { it.mediaId })
        assertEquals(1, result.startIndex)
    }

    @Test
    fun coldBrowseShowsTheRestoredStationsWithoutAdoptingThem() {
        restored = saved
        entries = emptyList()
        val caller = controller(own, 1000)
        assertEquals(
            listOf("x", "y"),
            callback.onGetChildren(session, caller, BrowseTree.STATIONS_ID, 0, 50, null).get().value!!.map { it.mediaId },
        )
        assertEquals(1, callback.onGetChildren(session, caller, BrowseTree.ROOT_ID, 0, 50, null).get().value!!.size)
        assertEquals(LibraryResult.RESULT_SUCCESS, callback.onGetItem(session, caller, "y").code())
        assertTrue(calls.none { it.startsWith("adopt") })
    }

    @Test
    fun coldBrowseIsDeniedToControllersThatCannotBrowse() {
        restored = saved
        entries = emptyList()
        assertEquals(
            LibraryResult.RESULT_ERROR_PERMISSION_DENIED,
            callback.onGetChildren(session, controller("other.app", 2000), BrowseTree.STATIONS_ID, 0, 50, null).code(),
        )
    }

    @Test
    fun aColdTapAdoptsTheRestoredListAndStartsAtTheTappedStation() {
        restored = saved
        entries = emptyList()
        val tap = MediaItem.Builder().setMediaId("y").build()
        val result = carCallback.onSetMediaItems(session, controller(gearhead, 3000), listOf(tap), C.INDEX_UNSET, C.TIME_UNSET).get()
        assertEquals(listOf("adopt(2)"), calls)
        assertEquals(1, result.startIndex)
        assertTrue(carCallback.onSetMediaItems(session, controller(gearhead, 3000), listOf(MediaItem.Builder().setMediaId("nope").build()), 0, 0).isFailed())
    }

    @Test
    fun aLiveListIsNeverReplacedByTheRestoredOne() {
        restored = saved
        carCallback.onSetMediaItems(session, controller(gearhead, 3000), listOf(MediaItem.Builder().setMediaId("b").build()), 0, 0).get()
        assertTrue(calls.none { it.startsWith("adopt") })
        assertEquals(
            listOf("a", "b"),
            callback.onGetChildren(session, controller(own, 1000), BrowseTree.STATIONS_ID, 0, 50, null).get().value!!.map { it.mediaId },
        )
    }

    @Test
    fun resumptionWithNothingToResumeIsEmptyAndNeverFails() {
        entries = emptyList()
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
