package me.sithiramunasinghe.flutter.flutter_radio_player.core

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.PlaybackStatus
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerError
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerErrorCode
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerOptionsInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private class FakeView(
    var ids: List<String> = emptyList(),
    override var currentIndex: Int = 0,
    override var playWhenReady: Boolean = false,
    override var isPlaying: Boolean = false,
    override var volume: Float = 1f,
    override var isIdle: Boolean = false,
    override var mediaTitle: String? = null,
    override var mediaTitleItemId: String? = "m1",
) : PlayerView {
    override val mediaItemCount: Int get() = ids.size
    override fun mediaIdAt(index: Int): String = ids[index]
}

class StateHolderTest {
    private val a = RadioSourceInfo("https://a.example/s", title = "A")
    private val b = RadioSourceInfo("https://b.example/s", title = "B")
    private val entries = listOf(Entry("m1", a), Entry("m2", b))
    private val networkError = RadioPlayerError(RadioPlayerErrorCode.NETWORK, "down")

    private fun state(
        revision: Long = 1,
        error: Tagged<RadioPlayerError>? = null,
        reconnecting: Boolean = false,
    ) = ServiceState(revision, entries, RadioPlayerOptionsInfo(), error, reconnecting)

    @Test
    fun emptyPlayerIsIdleWithItsVolume() {
        val snapshot = StateHolder("App").snapshot(FakeView(volume = 0.4f))!!
        assertEquals(PlaybackStatus.IDLE, snapshot.status)
        assertEquals(0.4f, snapshot.volume)
        assertNull(snapshot.currentIndex)
    }

    @Test
    fun timelineAndListMustAgree() {
        val holder = StateHolder("App").apply { service = state() }
        assertNull(holder.snapshot(FakeView(ids = listOf("m1"))))
        assertNull(holder.snapshot(FakeView(ids = listOf("m2", "m1"))))
        assertEquals(listOf(a, b), holder.snapshot(FakeView(ids = listOf("m1", "m2")))!!.sources)
    }

    @Test
    fun statusFollowsPlayIntentAndRendering() {
        val holder = StateHolder("App").apply { service = state() }
        val view = FakeView(ids = listOf("m1", "m2"), currentIndex = 1)
        assertEquals(PlaybackStatus.PAUSED, holder.snapshot(view)!!.status)
        view.playWhenReady = true
        assertEquals(PlaybackStatus.LOADING, holder.snapshot(view)!!.status)
        view.isPlaying = true
        assertEquals(PlaybackStatus.PLAYING, holder.snapshot(view)!!.status)
        assertEquals(b, holder.snapshot(view)!!.currentSource)
    }

    @Test
    fun errorOnlyForItsItem() {
        val holder = StateHolder("App").apply { service = state(error = Tagged("m1", networkError, 2)) }
        val view = FakeView(ids = listOf("m1", "m2"), playWhenReady = true)
        val first = holder.snapshot(view)!!
        assertEquals(networkError, first.error)
        assertEquals(PlaybackStatus.ERROR, first.status)

        view.currentIndex = 1
        val second = holder.snapshot(view)!!
        assertNull(second.error)
        assertEquals(PlaybackStatus.LOADING, second.status)
    }

    @Test
    fun nowPlayingIsTheControllerTitleWhenItDiffersFromTheStationTitle() {
        val holder = StateHolder("App").apply { service = state() }
        val view = FakeView(ids = listOf("m1", "m2"), mediaTitle = "Song")
        assertEquals("Song", holder.snapshot(view)!!.nowPlayingTitle)
        view.mediaTitle = "A"
        assertNull(holder.snapshot(view)!!.nowPlayingTitle)
        view.mediaTitle = ""
        assertNull(holder.snapshot(view)!!.nowPlayingTitle)
        view.mediaTitle = null
        assertNull(holder.snapshot(view)!!.nowPlayingTitle)
    }

    @Test
    fun theStationTitleIsTheAppNameWhenTheSourceHasNone() {
        val untitled = RadioSourceInfo("https://c.example/s")
        val holder = StateHolder("App").apply {
            service = ServiceState(1, listOf(Entry("m1", untitled)), RadioPlayerOptionsInfo(), null)
        }
        val view = FakeView(ids = listOf("m1"), mediaTitle = "App")
        assertNull(holder.snapshot(view)!!.nowPlayingTitle)
        view.mediaTitle = "Song"
        assertEquals("Song", holder.snapshot(view)!!.nowPlayingTitle)
    }

    @Test
    fun aTitleOfAnotherItemIsStaleAfterAMaskedSwitch() {
        val holder = StateHolder("App").apply { service = state() }
        val view = FakeView(ids = listOf("m1", "m2"), mediaTitle = "Song", currentIndex = 1)
        assertNull(holder.snapshot(view)!!.nowPlayingTitle)
        view.mediaTitleItemId = "m2"
        assertEquals("Song", holder.snapshot(view)!!.nowPlayingTitle)
    }

    @Test
    fun aTerminalErrorHidesTheTitle() {
        val view = FakeView(ids = listOf("m1", "m2"), mediaTitle = "Song")
        val failed = StateHolder("App").apply { service = state(error = Tagged("m1", networkError, 2)) }
        assertNull(failed.snapshot(view)!!.nowPlayingTitle)
        val retrying = StateHolder("App").apply { service = state(error = Tagged("m1", networkError, 2), reconnecting = true) }
        assertEquals("Song", retrying.snapshot(view)!!.nowPlayingTitle)
    }

    @Test
    fun idleHidesTheTitleExceptWhileReconnecting() {
        val view = FakeView(ids = listOf("m1", "m2"), mediaTitle = "Song", isIdle = true)
        assertNull(StateHolder("App").apply { service = state() }.snapshot(view)!!.nowPlayingTitle)
        val reconnecting = StateHolder("App").apply { service = state(reconnecting = true) }
        assertEquals("Song", reconnecting.snapshot(view)!!.nowPlayingTitle)
    }

    @Test
    fun reconnectingShowsLoadingWithTheErrorEvenWhileAudioStillPlays() {
        val holder = StateHolder("App").apply { service = state(error = Tagged("m1", networkError, 2), reconnecting = true) }
        val view = FakeView(ids = listOf("m1", "m2"), playWhenReady = true, isPlaying = true)
        val snapshot = holder.snapshot(view)!!
        assertEquals(PlaybackStatus.LOADING, snapshot.status)
        assertEquals(networkError, snapshot.error)
    }

    @Test
    fun pauseHidesTheReconnectAtOnce() {
        val holder = StateHolder("App").apply { service = state(error = Tagged("m1", networkError, 2), reconnecting = true) }
        val view = FakeView(ids = listOf("m1", "m2"), playWhenReady = false)
        holder.clearErrorLocally()
        val snapshot = holder.snapshot(view)!!
        assertEquals(PlaybackStatus.PAUSED, snapshot.status)
        assertNull(snapshot.error)
    }
}
