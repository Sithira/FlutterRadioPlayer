package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class CarSupportTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun install(metaData: Bundle?) {
        val info = PackageInfo().apply {
            packageName = app.packageName
            applicationInfo = ApplicationInfo().apply {
                packageName = app.packageName
                this.metaData = metaData
            }
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test
    fun offWithoutTheMetaData() {
        install(null)
        assertFalse(app.carSupportEnabled())
    }

    @Test
    fun offForAnythingButTrue() {
        install(Bundle().apply { putString(CAR_SUPPORT_META_DATA, "yes") })
        assertFalse(app.carSupportEnabled())
        install(Bundle().apply { putBoolean(CAR_SUPPORT_META_DATA, false) })
        assertFalse(app.carSupportEnabled())
    }

    @Test
    fun onWhenTheHostSetsItToTrue() {
        install(Bundle().apply { putBoolean(CAR_SUPPORT_META_DATA, true) })
        assertTrue(app.carSupportEnabled())
    }
}
