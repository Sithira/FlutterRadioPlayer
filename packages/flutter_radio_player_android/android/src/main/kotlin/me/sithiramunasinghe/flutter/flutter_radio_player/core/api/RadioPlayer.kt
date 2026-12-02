package me.sithiramunasinghe.flutter.flutter_radio_player.core.api

public object RadioPlayer {
    @Volatile
    internal var restoreProvider: RadioPlayerRestoreProvider? = null
        private set

    @JvmStatic
    public fun setRestoreProvider(provider: RadioPlayerRestoreProvider?) {
        restoreProvider = provider
    }
}
