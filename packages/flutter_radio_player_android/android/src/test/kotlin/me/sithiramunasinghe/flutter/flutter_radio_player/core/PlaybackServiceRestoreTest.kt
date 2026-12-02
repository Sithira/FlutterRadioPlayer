package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayer
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerRestoreProvider
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ServiceController
import org.robolectric.Shadows.shadowOf

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlaybackServiceRestoreTest {
    private val app = RuntimeEnvironment.getApplication()
    private var controller: MediaController? = null
    private var service: ServiceController<PlaybackService>? = null

    @After
    fun tearDown() {
        RadioPlayer.setRestoreProvider(null)
        stop()
    }

    private fun stop() {
        controller?.release()
        controller = null
        idle()
        service?.destroy()
        service = null
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun startService() {
        val built = Robolectric.buildService(PlaybackService::class.java).create()
        service = built
        val created = built.get()
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, PlaybackService::class.java),
            created.onBind(Intent("androidx.media3.session.MediaLibraryService")),
        )
    }

    private fun connect(): MediaController {
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        idle()
        return future.get().also { controller = it }
    }

    private val stations = listOf(
        RadioSourceInfo(url = "https://a.example/s", id = "a", title = "Alpha"),
        RadioSourceInfo(url = "https://b.example/s", id = "b", title = "Beta"),
    )

    @Test
    fun playWithAProviderRestoresTheListAndStartsTheCurrentStation() {
        RadioPlayer.setRestoreProvider(RadioPlayerRestoreProvider { RestoredPlayer(stations, 1) })
        startService()
        val c = connect()
        c.play()
        idle()
        assertEquals(2, c.mediaItemCount)
        assertEquals(1, c.currentMediaItemIndex)
        assertTrue(c.playWhenReady)
    }

    @Test
    fun startingTheServiceOrConnectingNeverRestores() {
        var calls = 0
        RadioPlayer.setRestoreProvider(
            RadioPlayerRestoreProvider {
                calls++
                RestoredPlayer(stations, 0)
            },
        )
        startService()
        val c = connect()
        idle()
        assertEquals(0, calls)
        assertEquals(0, c.mediaItemCount)
        assertFalse(c.playWhenReady)
    }

    @Test
    fun withoutAProviderNothingIsLoaded() {
        startService()
        val c = connect()
        c.play()
        idle()
        assertEquals(0, c.mediaItemCount)
    }

    @Test
    fun aProviderThatThrowsOrReturnsNothingLoadsNothingAndDoesNotCrash() {
        val providers = listOf(
            RadioPlayerRestoreProvider { throw IllegalStateException("corrupt") },
            RadioPlayerRestoreProvider { null },
            RadioPlayerRestoreProvider { RestoredPlayer(emptyList(), 0) },
        )
        for (provider in providers) {
            RadioPlayer.setRestoreProvider(provider)
            startService()
            val c = connect()
            c.play()
            idle()
            assertEquals(0, c.mediaItemCount)
            stop()
        }
    }

    @Test
    fun anIndexOutsideTheListStartsTheFirstStation() {
        RadioPlayer.setRestoreProvider(RadioPlayerRestoreProvider { RestoredPlayer(stations, 7) })
        startService()
        val c = connect()
        c.play()
        idle()
        assertEquals(0, c.currentMediaItemIndex)
    }

    @Test
    fun restoredAssetAndWebArtworkReachTheSessionMetadata() {
        val pictured = listOf(
            RadioSourceInfo(url = "https://a.example/s", artwork = "asset:///flutter_assets/images/a.jpg"),
            RadioSourceInfo(url = "https://b.example/s", artwork = "https://b.example/logo.png"),
        )
        RadioPlayer.setRestoreProvider(RadioPlayerRestoreProvider { RestoredPlayer(pictured, 0) })
        startService()
        val c = connect()
        c.play()
        idle()
        assertEquals(
            listOf("asset:///flutter_assets/images/a.jpg", "https://b.example/logo.png"),
            (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaMetadata.artworkUri.toString() },
        )
    }

    @Test
    fun aRemovedProviderRestoresNothing() {
        RadioPlayer.setRestoreProvider(RadioPlayerRestoreProvider { RestoredPlayer(stations, 0) })
        RadioPlayer.setRestoreProvider(null)
        startService()
        val c = connect()
        c.play()
        idle()
        assertEquals(0, c.mediaItemCount)
    }
}
