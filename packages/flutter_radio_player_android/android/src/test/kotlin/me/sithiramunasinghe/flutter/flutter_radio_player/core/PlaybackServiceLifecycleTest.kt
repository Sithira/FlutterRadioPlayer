package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerCallback
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlaybackServiceLifecycleTest {
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun bothClientsReleaseTheirControllersAndTheServiceDestroysCleanly() {
        val app = RuntimeEnvironment.getApplication()
        val controller = Robolectric.buildService(PlaybackService::class.java).create()
        val service = controller.get()
        val name = ComponentName(app, PlaybackService::class.java)
        shadowOf(app).setComponentNameAndServiceForBindService(
            name,
            service.onBind(Intent("androidx.media3.session.MediaLibraryService")),
        )
        assertTrue(ServiceLiveness.isRunning)

        val first = RadioPlayerClient(app)
        val second = RadioPlayerClient(app)
        var received = 0
        val callback = RadioPlayerCallback { _, _ -> received++ }
        first.setSources(listOf(RadioSourceInfo(url = "https://a.example/s")), callback)
        second.setSources(listOf(RadioSourceInfo(url = "https://a.example/s")), callback)
        idle()
        assertEquals(2, received)

        val session = service.sessions.single()
        fun clientControllers() = session.connectedControllers.count { !session.isMediaNotificationController(it) }
        assertEquals(2, clientControllers())

        first.release()
        idle()
        assertEquals(1, clientControllers())
        second.release()
        idle()
        assertEquals(0, clientControllers())

        controller.destroy()
        assertFalse(ServiceLiveness.isRunning)
    }
}
