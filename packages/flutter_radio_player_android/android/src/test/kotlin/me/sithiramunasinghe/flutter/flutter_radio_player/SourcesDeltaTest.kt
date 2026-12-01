package me.sithiramunasinghe.flutter.flutter_radio_player

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.PlaybackStatus
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerSnapshot
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SourcesDeltaTest {
    private val first = listOf(RadioSourceInfo("https://a.example/s", title = "A"), RadioSourceInfo("https://b.example/s"))
    private val second = listOf(RadioSourceInfo("https://c.example/s"))

    private fun snapshot(sources: List<RadioSourceInfo>, volume: Float = 1f) =
        RadioPlayerSnapshot(PlaybackStatus.PAUSED, sources, 0, null, volume, null)

    @Test
    fun theFirstEventCarriesTheFullList() {
        val message = SourcesDelta().event(snapshot(first))
        assertEquals(listOf("https://a.example/s", "https://b.example/s"), message.sources!!.map { it.id })
    }

    @Test
    fun anEventWithTheSameListCarriesNone() {
        val delta = SourcesDelta()
        delta.event(snapshot(first))
        assertNull(delta.event(snapshot(first.toList(), volume = 0.5f)).sources)
    }

    @Test
    fun theEventAfterAListChangeCarriesTheNewListOnce() {
        val delta = SourcesDelta()
        delta.event(snapshot(first))
        assertEquals(listOf("https://c.example/s"), delta.event(snapshot(second)).sources!!.map { it.id })
        assertNull(delta.event(snapshot(second)).sources)
    }

    @Test
    fun aRetitledSourceCountsAsAChange() {
        val delta = SourcesDelta()
        delta.event(snapshot(first))
        val retitled = listOf(RadioSourceInfo("https://a.example/s", title = "A2"), first[1])
        assertNotNull(delta.event(snapshot(retitled)).sources)
    }

    @Test
    fun eachReceiverTracksItsOwnList() {
        val one = SourcesDelta()
        val other = SourcesDelta()
        one.event(snapshot(first))
        assertNull(one.event(snapshot(first)).sources)
        assertNotNull(other.event(snapshot(first)).sources)
    }

    @Test
    fun anEmptyListIsStillSentOnceToANewReceiver() {
        val delta = SourcesDelta()
        assertEquals(0, delta.event(snapshot(emptyList())).sources!!.size)
        assertNull(delta.event(snapshot(emptyList())).sources)
    }

    @Test
    fun aReplyMessageCanOmitTheList() {
        assertNull(snapshot(first).toMessage(withSources = false).sources)
        assertEquals(2, snapshot(first).toMessage(withSources = true).sources!!.size)
    }
}
