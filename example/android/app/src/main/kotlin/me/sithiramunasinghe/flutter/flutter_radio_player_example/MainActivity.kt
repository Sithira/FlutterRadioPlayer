package me.sithiramunasinghe.flutter.flutter_radio_player_example

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import io.flutter.FlutterInjector
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineGroup
import io.flutter.embedding.engine.dart.DartExecutor
import io.flutter.plugin.common.MethodChannel
import io.flutter.view.FlutterCallbackInformation
import me.sithiramunasinghe.flutter.flutter_radio_player.core.RadioPlayerClient

class MainActivity : FlutterActivity() {
    private var secondEngine: FlutterEngine? = null
    private var focusRequest: AudioFocusRequest? = null

    // Lets the conformance tests run a second engine against the shared player (C11).
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "frp_example_store").setMethodCallHandler { call, result ->
            if (call.method == "directory") result.success(RestoreStore.directory(this).path) else result.notImplemented()
        }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "frp_test_host").setMethodCallHandler { call, result ->
            when (call.method) {
                "spawnSecondEngine" -> {
                    secondEngine?.destroy()
                    val callback = FlutterCallbackInformation.lookupCallbackInformation((call.arguments as Number).toLong())
                    val entrypoint = DartExecutor.DartEntrypoint(
                        FlutterInjector.instance().flutterLoader().findAppBundlePath(),
                        callback.callbackLibraryPath,
                        callback.callbackName,
                    )
                    secondEngine = FlutterEngineGroup(this).createAndRunEngine(this, entrypoint)
                    result.success(null)
                }
                "coreExists" -> {
                    val client = RadioPlayerClient(this)
                    result.success(client.snapshot.sources.size >= 0)
                    client.release()
                }
                "requestAudioFocus" -> result.success(requestAudioFocus(call.arguments as Boolean))
                "abandonAudioFocus" -> {
                    abandonAudioFocus()
                    result.success(null)
                }
                "playerNotification" -> result.success(playerNotification())
                "destroySecondEngine" -> {
                    secondEngine?.destroy()
                    secondEngine = null
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun requestAudioFocus(transient: Boolean): Int {
        abandonAudioFocus()
        val request = AudioFocusRequest.Builder(
            if (transient) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN,
        )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener {}
            .build()
        focusRequest = request
        return getSystemService(AudioManager::class.java).requestAudioFocus(request)
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun playerNotification(): Map<String, String?>? {
        val notification = getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull() ?: return null
        val extras = notification.notification.extras
        val token = @Suppress("DEPRECATION") extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        val metadata = token?.let { MediaController(this, it).metadata }
        return mapOf(
            "title" to extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            "text" to extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            "sessionTitle" to metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            "sessionArtist" to metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            "smallIcon" to notification.notification.smallIcon?.let { resources.getResourceEntryName(it.resId) },
        )
    }
}
