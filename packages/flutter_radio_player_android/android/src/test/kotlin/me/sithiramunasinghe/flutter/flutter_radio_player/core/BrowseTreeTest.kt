package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.net.Uri
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.PlaybackStatus
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioPlayerSnapshot
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.toMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowseTreeTest {
    private val sources = listOf(
        RadioSourceInfo(url = "https://a.example/s", id = "a", title = "Alpha", artwork = "https://a.example/logo.png"),
        RadioSourceInfo(url = "https://b.example/s", id = "b", title = null),
        RadioSourceInfo(url = "https://c.example/s", id = "a", title = "Alpha duplicate"),
    )
    private val tree = BrowseTree("App", "Stations", "Untitled") { source -> Uri.parse("content://x/a/${source.id}") }

    @Test
    fun rootHasOneStationsChildOnlyWhenThereAreSources() {
        assertEquals(listOf(BrowseTree.STATIONS_ID), tree.children(BrowseTree.ROOT_ID, sources)!!.map { it.mediaId })
        assertEquals(emptyList<String>(), tree.children(BrowseTree.ROOT_ID, emptyList())!!.map { it.mediaId })
        assertNull(tree.children("unknown", sources))
    }

    @Test
    fun stationsListEachDistinctIdOnceInOrderWithTitlesAndArtwork() {
        val items = tree.children(BrowseTree.STATIONS_ID, sources)!!
        assertEquals(listOf("a", "b"), items.map { it.mediaId })
        assertEquals(listOf("Alpha", "Untitled"), items.map { it.mediaMetadata.title.toString() })
        assertEquals(listOf("content://x/a/a", "content://x/a/b"), items.map { it.mediaMetadata.artworkUri.toString() })
        assertEquals(listOf(true, true), items.map { it.mediaMetadata.isPlayable })
    }

    @Test
    fun aRepeatedIdResolvesToItsFirstSource() {
        assertEquals(0, tree.indexOf("a", sources))
        assertEquals(1, tree.indexOf("b", sources))
        assertNull(tree.indexOf("zzz", sources))
        assertEquals("Alpha", tree.item("a", sources)!!.mediaMetadata.title.toString())
    }

    @Test
    fun browseItemsMatchTheSourcesInThePigeonStateMessageOfTheSameCoreState() {
        val snapshot = RadioPlayerSnapshot(PlaybackStatus.PAUSED, sources, 0, null, 1f, null)
        val message = snapshot.toMessage()
        val items = tree.children(BrowseTree.STATIONS_ID, snapshot.sources)!!
        val expected = message.sources!!.distinctBy { it.id }
        assertEquals(expected.map { it.id }, items.map { it.mediaId })
        assertEquals(expected.map { it.title ?: "Untitled" }, items.map { it.mediaMetadata.title.toString() })
    }
}
