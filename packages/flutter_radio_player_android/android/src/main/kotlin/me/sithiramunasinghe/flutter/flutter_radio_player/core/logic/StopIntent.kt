package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

internal class StopIntent {
    private var requested = false

    fun request() {
        requested = true
    }

    fun clear() {
        requested = false
    }

    fun removesNotification(idle: Boolean, playWhenReady: Boolean): Boolean = requested && idle && !playWhenReady
}
