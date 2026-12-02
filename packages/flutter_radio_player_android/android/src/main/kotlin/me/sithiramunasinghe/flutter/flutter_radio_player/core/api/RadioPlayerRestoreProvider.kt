package me.sithiramunasinghe.flutter.flutter_radio_player.core.api

import android.content.Context

public fun interface RadioPlayerRestoreProvider {
    public fun restore(context: Context): RestoredPlayer?
}
