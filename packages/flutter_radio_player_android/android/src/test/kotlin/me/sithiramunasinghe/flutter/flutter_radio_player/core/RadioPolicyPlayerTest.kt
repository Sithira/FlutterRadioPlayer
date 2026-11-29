package me.sithiramunasinghe.flutter.flutter_radio_player.core

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.extractor.metadata.icy.IcyInfo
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
}

@RunWith(RobolectricTestRunner::class)
class RadioPolicyPlayerTest {
    private lateinit var exo: ExoPlayer
    private lateinit var emitting: EmittingPlayer
    private lateinit var player: RadioPolicyPlayer
    private var reconnecting = false

    @Before
    fun setUp() {
        exo = TestExoPlayerBuilder(RuntimeEnvironment.getApplication()).build()
        emitting = EmittingPlayer(exo)
        player = RadioPolicyPlayer(emitting, "App") { reconnecting }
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
    fun withoutIcyTheTitleIsTheStationAndTheArtistIsTheApp() {
        stations()
        assertEquals("Station A", player.mediaMetadata.title)
        assertEquals("App", player.mediaMetadata.artist)
        exo.seekToDefaultPosition(1)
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
        exo.seekToDefaultPosition(1)
        idle()
        assertEquals("m2", player.mediaMetadata.extras!!.getString(ITEM_ID_EXTRA))
    }

    @Test
    fun aSourceSwitchClearsTheIcyTitle() {
        stations()
        emitting.emitIcy("Song")
        idle()
        exo.seekToDefaultPosition(1)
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
}
