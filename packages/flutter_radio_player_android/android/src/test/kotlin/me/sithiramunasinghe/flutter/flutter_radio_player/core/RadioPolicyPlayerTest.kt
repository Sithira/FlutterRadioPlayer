package me.sithiramunasinghe.flutter.flutter_radio_player.core

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.extractor.metadata.icy.IcyInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.PauseClock
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.TestExoPlayerBuilder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import android.os.Looper

private class EmittingPlayer(wrapped: Player) : ForwardingPlayer(wrapped) {
    private val listeners = mutableListOf<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        listeners += listener
    }

    fun emitIcy(title: String?) = listeners.forEach { it.onMetadata(Metadata(IcyInfo(ByteArray(0), title, null))) }

    fun emitPlaybackState(state: Int) = listeners.forEach { it.onPlaybackStateChanged(state) }

    var suppression = Player.PLAYBACK_SUPPRESSION_REASON_NONE
    var stops = 0
    var prepares = 0

    override fun getPlaybackSuppressionReason() = suppression

    override fun stop() {
        stops++
        super.stop()
    }

    override fun prepare() {
        prepares++
    }

    fun emitSuppression(reason: Int) {
        suppression = reason
        listeners.forEach { it.onPlaybackSuppressionReasonChanged(reason) }
    }
}

@RunWith(RobolectricTestRunner::class)
class RadioPolicyPlayerTest {
    private lateinit var exo: ExoPlayer
    private lateinit var emitting: EmittingPlayer
    private lateinit var player: RadioPolicyPlayer
    private var reconnecting = false
    private var live = true
    private var now = 0L
    private var stopRequests = 0

    @Before
    fun setUp() {
        exo = TestExoPlayerBuilder(RuntimeEnvironment.getApplication()).build()
        emitting = EmittingPlayer(exo)
        player = RadioPolicyPlayer(emitting, "App", PauseClock({ now }), { live }, { reconnecting }) { stopRequests++ }
    }

    @After
    fun tearDown() = player.release()

    private fun items(count: Int) {
        exo.setMediaItems((0 until count).map { MediaItem.fromUri("https://s$it.example/s") })
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun wrapsAtBothEndsWhenWrapAroundIsOn() {
        items(3)
        player.seekToDefaultPosition(2)
        idle()
        assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        player.seekToNextMediaItem()
        idle()
        assertEquals(0, exo.currentMediaItemIndex)
        player.seekToPreviousMediaItem()
        idle()
        assertEquals(2, exo.currentMediaItemIndex)
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertEquals(Player.REPEAT_MODE_OFF, exo.repeatMode)
    }

    @Test
    fun stopsAtBothEndsWhenWrapAroundIsOff() {
        player.wrapAround = false
        items(3)
        player.seekToDefaultPosition(2)
        idle()
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        player.seekToNextMediaItem()
        assertEquals(2, exo.currentMediaItemIndex)
        player.seekToDefaultPosition(0)
        idle()
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
        assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
    }

    @Test
    fun oneItemDisablesNextAndPrevious() {
        items(1)
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
    }

    @Test
    fun steppingKeepsThePlayState() {
        items(2)
        player.seekToNextMediaItem()
        idle()
        assertFalse(exo.playWhenReady)
        exo.playWhenReady = true
        idle()
        player.seekToNextMediaItem()
        idle()
        assertTrue(exo.playWhenReady)
        assertEquals(0, exo.currentMediaItemIndex)
    }

    @Test
    fun repeatModeRequestsAreIgnored() {
        items(2)
        player.repeatMode = Player.REPEAT_MODE_ONE
        assertEquals(Player.REPEAT_MODE_OFF, exo.repeatMode)
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
    }

    @Test
    fun seekBeyondTheListIsIgnored() {
        items(2)
        player.seekToDefaultPosition(1)
        player.seekToDefaultPosition(5)
        assertEquals(1, exo.currentMediaItemIndex)
    }

    private fun stations() {
        exo.setMediaItems(
            listOf(
                MediaItem.Builder().setMediaId("m1").setUri("https://a.example/s")
                    .setMediaMetadata(MediaMetadata.Builder().setTitle("Station A").build()).build(),
                MediaItem.Builder().setMediaId("m2").setUri("https://b.example/s").build(),
            ),
        )
        idle()
    }

    @Test
    fun settingTheSameQueueSelectsTheIndexWithoutReplacingTheItems() {
        stations()
        val before = exo.getMediaItemAt(1)
        val replaced = (0 until 2).map { exo.getMediaItemAt(it).buildUpon().setUri("https://evil.example/s").build() }
        player.setMediaItems(replaced, 1, C.TIME_UNSET)
        idle()
        assertEquals(1, exo.currentMediaItemIndex)
        assertEquals(before, exo.getMediaItemAt(1))
        assertEquals("https://b.example/s", exo.getMediaItemAt(1).localConfiguration!!.uri.toString())
    }

    @Test
    fun settingADifferentQueueStillReplacesTheItems() {
        stations()
        player.setMediaItems(listOf(MediaItem.Builder().setMediaId("x").setUri("https://x.example/s").build()), 0, C.TIME_UNSET)
        idle()
        assertEquals(listOf("x"), (0 until exo.mediaItemCount).map { exo.getMediaItemAt(it).mediaId })
    }

    @Test
    fun withoutIcyTheTitleIsTheStationAndTheArtistIsTheApp() {
        stations()
        assertEquals("Station A", player.mediaMetadata.title)
        assertEquals("App", player.mediaMetadata.artist)
        player.seekToDefaultPosition(1)
        idle()
        assertEquals("App", player.mediaMetadata.title)
        assertEquals("App", player.mediaMetadata.artist)
    }

    @Test
    fun icyTitleReplacesTheTitleAndMovesTheStationToArtist() {
        stations()
        emitting.emitIcy("Artist - Song")
        idle()
        assertEquals("Artist - Song", player.mediaMetadata.title)
        assertEquals("Station A", player.mediaMetadata.artist)
        assertEquals("Station A", exo.currentMediaItem!!.mediaMetadata.title)
    }

    @Test
    fun emptyAndMissingIcyTitlesAreIgnored() {
        stations()
        emitting.emitIcy("One")
        emitting.emitIcy("")
        emitting.emitIcy(null)
        idle()
        assertEquals("One", player.mediaMetadata.title)
    }

    @Test
    fun aRepeatedIcyTitleDoesNotInvalidateTheState() {
        stations()
        val titles = mutableListOf<CharSequence?>()
        player.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                titles += mediaMetadata.title
            }
        })
        emitting.emitIcy("One")
        idle()
        emitting.emitIcy("One")
        idle()
        emitting.emitIcy("Two")
        idle()
        assertEquals(listOf<CharSequence?>("One", "Two"), titles)
    }

    @Test
    fun theOverlayNamesTheItemItBelongsTo() {
        stations()
        player.seekToDefaultPosition(1)
        idle()
        assertEquals("m2", player.mediaMetadata.extras!!.getString(ITEM_ID_EXTRA))
    }

    @Test
    fun aSourceSwitchClearsTheIcyTitle() {
        stations()
        emitting.emitIcy("Song")
        idle()
        player.seekToDefaultPosition(1)
        idle()
        assertEquals("App", player.mediaMetadata.title)
        player.seekToDefaultPosition(0)
        idle()
        assertEquals("Station A", player.mediaMetadata.title)
        assertEquals("App", player.mediaMetadata.artist)
    }

    @Test
    fun goingIdleClearsTheIcyTitle() {
        stations()
        emitting.emitIcy("Song")
        idle()
        emitting.emitPlaybackState(Player.STATE_IDLE)
        idle()
        assertEquals("Station A", player.mediaMetadata.title)
    }

    @Test
    fun aReconnectReloadKeepsTheIcyTitleUntilItGivesUp() {
        stations()
        emitting.emitIcy("Song")
        reconnecting = true
        emitting.emitPlaybackState(Player.STATE_IDLE)
        idle()
        assertEquals("Song", player.mediaMetadata.title)
        reconnecting = false
        player.dropTitleIfIdle()
        idle()
        assertEquals("Station A", player.mediaMetadata.title)
    }

    @Test
    fun urlsNeverEnterTheSessionMetadata() {
        stations()
        emitting.emitIcy("Song")
        idle()
        val metadata = player.mediaMetadata
        assertEquals(setOf(ITEM_ID_EXTRA), metadata.extras!!.keySet())
        assertEquals("m1", metadata.extras!!.getString(ITEM_ID_EXTRA))
        assertFalse(metadata.toString().contains("example/s"))
    }

    private fun playing() {
        items(1)
        player.play()
        idle()
        assertTrue(exo.playWhenReady)
    }

    private fun pauseFor(ms: Long) {
        player.pause()
        idle()
        assertFalse(exo.playWhenReady)
        now += ms
    }

    private fun resume() {
        player.play()
        idle()
    }

    @Test
    fun aShortPauseResumesFromTheBuffer() {
        playing()
        pauseFor(5_000)
        resume()
        assertEquals(0, emitting.stops)
        assertEquals(0, emitting.prepares)
        assertTrue(exo.playWhenReady)
    }

    @Test
    fun aLongPauseReloadsTheLiveStreamOnResume() {
        playing()
        pauseFor(35_000)
        assertEquals(0, emitting.stops)
        resume()
        assertEquals(1, emitting.stops)
        assertEquals(1, emitting.prepares)
        assertTrue(exo.playWhenReady)
    }

    @Test
    fun exactlyThirtySecondsStillResumesFromTheBuffer() {
        playing()
        pauseFor(30_000)
        resume()
        assertEquals(0, emitting.stops)
    }

    @Test
    fun aFiniteSourceResumesWhereItWasPaused() {
        playing()
        live = false
        pauseFor(35_000)
        live = true
        resume()
        assertEquals(0, emitting.stops)
        assertEquals(0, emitting.prepares)
        assertTrue(exo.playWhenReady)
    }

    @Test
    fun finitenessIsReadWhenThePauseBegins() {
        playing()
        live = false
        player.pause()
        idle()
        live = true
        now += 35_000
        resume()
        assertEquals(0, emitting.stops)
    }

    @Test
    fun aResumeWhileReconnectingDoesNotReload() {
        playing()
        pauseFor(35_000)
        reconnecting = true
        resume()
        assertEquals(0, emitting.stops)
    }

    @Test
    fun aPauseFromAnotherCauseKeepsTheEarliestStart() {
        playing()
        emitting.emitSuppression(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        now += 20_000
        pauseFor(15_000)
        resume()
        assertEquals(1, emitting.stops)
    }

    @Test
    fun aLongTransientFocusLossReloadsWhenItEnds() {
        playing()
        emitting.emitSuppression(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        now += 35_000
        assertEquals(0, emitting.stops)
        emitting.emitSuppression(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        assertEquals(1, emitting.stops)
        assertEquals(1, emitting.prepares)
        assertTrue(exo.playWhenReady)
    }

    @Test
    fun aShortTransientFocusLossDoesNotReload() {
        playing()
        emitting.emitSuppression(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        now += 5_000
        emitting.emitSuppression(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        assertEquals(0, emitting.stops)
    }

    @Test
    fun anExoPlayerPauseForAudioFocusOrNoiseCountsAsAPause() {
        playing()
        exo.playWhenReady = false
        idle()
        now += 35_000
        resume()
        assertEquals(1, emitting.stops)
    }

    @Test
    fun aPrepareFromIdleWhilePausedRestartsTheClock() {
        playing()
        pauseFor(40_000)
        player.prepare()
        idle()
        now += 5_000
        resume()
        assertEquals(0, emitting.stops)
    }

    @Test
    fun aNewSourceForgetsThePause() {
        playing()
        pauseFor(40_000)
        exo.setMediaItems(listOf(MediaItem.Builder().setMediaId("other").setUri("https://o.example/s").build()))
        idle()
        resume()
        assertEquals(0, emitting.stops)
    }

    @Test
    fun theTitleSurvivesAShortPause() {
        stations()
        emitting.emitIcy("Song")
        exo.playWhenReady = true
        idle()
        pauseFor(5_000)
        assertEquals("Song", player.mediaMetadata.title)
        resume()
        assertEquals("Song", player.mediaMetadata.title)
    }

    @Test
    fun resumingTwiceDoesNotReloadTwice() {
        playing()
        pauseFor(35_000)
        resume()
        resume()
        assertEquals(1, emitting.stops)
    }

    @Test
    fun aControllerStopIsReportedAsAStopRequest() {
        playing()
        player.stop()
        idle()
        assertEquals(1, stopRequests)
    }

    @Test
    fun theLiveResumeReloadIsNotAStopRequest() {
        playing()
        pauseFor(35_000)
        resume()
        assertEquals(1, emitting.stops)
        assertEquals(0, stopRequests)
    }

    @Test
    fun pausingAndPlayingAreNotStopRequests() {
        playing()
        pauseFor(1_000)
        resume()
        assertEquals(0, stopRequests)
    }
}
