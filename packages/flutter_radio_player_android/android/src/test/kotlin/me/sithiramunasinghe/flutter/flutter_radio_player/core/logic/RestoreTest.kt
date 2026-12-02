package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class RestoreTest {
    private val sources = listOf(RadioSourceInfo(url = "https://a.example/s"), RadioSourceInfo(url = "https://b.example/s"))

    @Test
    fun emptyListIsNothingToRestore() {
        assertNull(normalized(RestoredPlayer(emptyList(), 0)))
    }

    @Test
    fun validIndexIsKept() {
        val restored = RestoredPlayer(sources, 1)
        assertSame(restored, normalized(restored))
    }

    @Test
    fun indexOutsideTheListFallsBackToTheFirstSource() {
        for (bad in listOf(-1, 2, 99, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertEquals(0, normalized(RestoredPlayer(sources, bad))!!.currentIndex)
        }
    }

    @Test
    fun theListIsCopiedSoLaterChangesByTheHostDoNotReachTheService() {
        val mutable = sources.toMutableList()
        val restored = RestoredPlayer(mutable, 0)
        mutable.clear()
        assertEquals(2, restored.sources.size)
    }
}
