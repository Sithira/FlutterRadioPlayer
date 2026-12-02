package me.sithiramunasinghe.flutter.flutter_radio_player_example

import android.content.Context
import me.sithiramunasinghe.flutter.flutter_radio_player.core.RadioPlayerClient
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.PlaybackStatus
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerCallback
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerListener
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerOptionsInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerSnapshot
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo

/**
 * Native host code driving the shared player with no Flutter engine, using only the
 * public core types. All methods run on the main thread, like the client itself.
 */
class HostPlayerSample(context: Context, private val onStatus: (PlaybackStatus) -> Unit) {
    private val client = RadioPlayerClient(context)
    private val listener = RadioPlayerListener { onSnapshot(it) }
    private val ignoreResult = RadioPlayerCallback { _, _ -> }

    fun start(stations: List<RadioSourceInfo>) {
        client.addListener(listener)
        client.setOptions(RadioPlayerOptionsInfo(stopOnTaskRemoved = false), ignoreResult)
        client.setSources(stations, 0, true) { snapshot, error ->
            if (error == null) onSnapshot(snapshot)
        }
    }

    fun togglePlayback() = client.playOrPause(ignoreResult)

    fun nextStation() = client.next(ignoreResult)

    fun stop() = client.stop(ignoreResult)

    fun release() {
        client.removeListener(listener)
        client.release()
    }

    private fun onSnapshot(snapshot: RadioPlayerSnapshot) {
        onStatus(snapshot.status)
    }
}
