package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.Context

internal fun Context.appLabel(): String = applicationInfo.loadLabel(packageManager).toString()
