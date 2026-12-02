package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

internal const val CAR_SUPPORT_META_DATA = "me.sithiramunasinghe.flutter_radio_player.CAR_SUPPORT"

internal fun Context.carSupportEnabled(): Boolean = try {
    val info = if (Build.VERSION.SDK_INT >= 33) {
        packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
    }
    info.metaData?.getBoolean(CAR_SUPPORT_META_DATA, false) == true
} catch (_: PackageManager.NameNotFoundException) {
    false
}
