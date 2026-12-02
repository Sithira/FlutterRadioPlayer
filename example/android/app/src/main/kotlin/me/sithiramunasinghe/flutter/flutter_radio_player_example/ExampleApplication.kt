package me.sithiramunasinghe.flutter.flutter_radio_player_example

import android.app.Application
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayer

class ExampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RadioPlayer.setRestoreProvider { RestoreStore.read(it) }
    }
}
