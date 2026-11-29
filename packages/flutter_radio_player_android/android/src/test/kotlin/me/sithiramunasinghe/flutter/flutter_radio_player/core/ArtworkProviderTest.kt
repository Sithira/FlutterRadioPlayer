package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ArtworkTarget
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
class ArtworkProviderTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 1, 2, 3, 4)
    private val requests = mutableListOf<RecordedRequest>()
    private lateinit var server: MockWebServer
    private val authority = ArtworkUri.authority(context)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return when (request.path?.substringBefore("?")) {
                    "/logo.png" -> MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(png))
                    "/text" -> MockResponse().setHeader("Content-Type", "text/html").setBody("<html>")
                    "/svg" -> MockResponse().setHeader("Content-Type", "image/svg+xml").setBody("<svg/>")
                    "/huge" -> MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(ByteArray(3 * 1024 * 1024)))
                    "/redirect" -> MockResponse().setResponseCode(302).setHeader("Location", "/logo.png")
                    "/to-file" -> MockResponse().setResponseCode(302).setHeader("Location", "file:///etc/hosts")
                    "/loop" -> MockResponse().setResponseCode(302).setHeader("Location", "/loop")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        ArtworkRegistry.clear()
        Robolectric.setupContentProvider(ArtworkProvider::class.java, authority)
    }

    @After
    fun tearDown() {
        server.shutdown()
        ArtworkRegistry.clear()
        File(context.cacheDir, "frp_artwork").deleteRecursively()
    }

    private fun publish(vararg artwork: String): List<Uri> {
        val sources = artwork.mapIndexed { i, a -> RadioSourceInfo(url = "https://stream.example/$i", id = "s$i", artwork = a) }
        ArtworkRegistry.publish(sources)
        return sources.map { ArtworkUri.build(context, ArtworkRegistry.tokenOf(it)!!) }
    }

    private fun read(uri: Uri): ByteArray = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun assertNotFound(uri: Uri) {
        try {
            context.contentResolver.openInputStream(uri)?.close()
            fail("expected $uri to fail")
        } catch (_: FileNotFoundException) {
        }
    }

    @Test
    fun uriMappingCarriesOnlyAnOpaqueIdAndRoundTrips() {
        val url = server.url("/logo.png").toString()
        val uri = publish(url).single()
        assertEquals("content", uri.scheme)
        assertEquals(authority, uri.authority)
        assertFalse(uri.toString().contains("logo"))
        assertFalse(uri.toString().contains(server.hostName))
        val token = ArtworkUri.token(uri)!!
        assertEquals(url, (ArtworkRegistry.resolve(token) as ArtworkTarget.Remote).url)
        assertEquals(token, ArtworkRegistry.tokenOf(RadioSourceInfo(url = "x", artwork = url)))
    }

    @Test
    fun theSameArtworkKeepsItsIdAcrossPublishes() {
        val url = server.url("/logo.png").toString()
        val first = publish(url).single()
        val second = publish(url, server.url("/other").toString())[0]
        assertEquals(first, second)
    }

    @Test
    fun downloadsOnceThenServesFromTheCache() {
        val uri = publish(server.url("/logo.png").toString()).single()
        assertTrue(png.contentEquals(read(uri)))
        assertTrue(png.contentEquals(read(uri)))
        assertEquals(1, requests.size)
        assertFalse(requests.single().headers.names().any { it.equals("Authorization", true) })
        val cacheDir = File(context.cacheDir, "frp_artwork")
        assertEquals(1, cacheDir.listFiles()!!.size)
        assertTrue(cacheDir.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun followsHttpRedirectsButNeverLeavesHttp() {
        val (ok, file, loop) = publish(server.url("/redirect").toString(), server.url("/to-file").toString(), server.url("/loop").toString())
        assertTrue(png.contentEquals(read(ok)))
        assertNotFound(file)
        assertNotFound(loop)
    }

    @Test
    fun rejectsNonImagesSvgOversizeAndErrors() {
        val uris = publish(
            server.url("/text").toString(),
            server.url("/svg").toString(),
            server.url("/huge").toString(),
            server.url("/missing").toString(),
        )
        uris.forEach(::assertNotFound)
        assertTrue(File(context.cacheDir, "frp_artwork").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aFailureIsRememberedBrieflyInsteadOfHammeringTheHost() {
        val uri = publish(server.url("/missing").toString()).single()
        repeat(3) { assertNotFound(uri) }
        assertEquals(1, requests.size)
    }

    @Test
    fun unknownMalformedAndTraversalIdsFailCleanly() {
        publish(server.url("/logo.png").toString())
        val base = "content://$authority"
        val bad = listOf(
            "$base/a/${"0".repeat(32)}",
            "$base/a/",
            "$base",
            "$base/a",
            "$base/a/..%2F..%2Fetc%2Fhosts",
            "$base/a/../../etc/hosts",
            "$base/a/%2e%2e",
            "$base/b/${"0".repeat(32)}",
            "$base/a/${"0".repeat(32)}/extra",
            "$base/a/${"G".repeat(32)}",
            "$base/a/frp-0",
            "$base/a/http%3A%2F%2F${server.hostName}%3A${server.port}%2Flogo.png",
            "$base/a/file%3A%2F%2F%2Fetc%2Fhosts",
        )
        for (u in bad) assertNotFound(Uri.parse(u))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun onlyReadModeIsServed() {
        val uri = publish(server.url("/logo.png").toString()).single()
        for (mode in listOf("w", "rw", "rwt", "wa", "")) {
            try {
                context.contentResolver.openFileDescriptor(uri, mode)?.close()
                fail("mode $mode")
            } catch (_: FileNotFoundException) {
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun thereIsNoQueryInsertUpdateOrDeleteSurface() {
        val uri = publish(server.url("/logo.png").toString()).single()
        val resolver = context.contentResolver
        assertNull(resolver.query(uri, null, null, null, null))
        for (action in listOf<() -> Any?>(
            { resolver.insert(uri, ContentValues()) },
            { resolver.update(uri, ContentValues(), null, null) },
            { resolver.delete(uri, null, null) },
        )) {
            try {
                action()
                fail("expected failure")
            } catch (_: UnsupportedOperationException) {
            }
        }
    }

    @Test
    fun theCacheStaysBounded() {
        val dir = File(context.cacheDir, "frp_artwork-bounded").apply { deleteRecursively() }
        val cache = ArtworkCache(dir, openAsset = { throw FileNotFoundException() }, maxCacheBytes = png.size * 3L)
        val targets = (0 until 8).map { ArtworkTarget.Remote(server.url("/logo.png").newBuilder().addQueryParameter("n", "$it").build().toString()) }
        targets.forEach { cache.fileFor(it) }
        assertTrue(dir.listFiles()!!.sumOf { it.length() } <= png.size * 3L)
        cache.clear()
        assertTrue(dir.listFiles()!!.isEmpty())
        dir.deleteRecursively()
    }

    @Test
    fun assetsComeOnlyFromTheListAndNeverEscapeTheAssetRoot() {
        val opened = mutableListOf<String>()
        val dir = File(context.cacheDir, "frp_artwork-assets").apply { deleteRecursively() }
        val cache = ArtworkCache(dir, openAsset = { opened += it; png.inputStream() })
        val target = ArtworkTarget.Asset("flutter_assets/assets/logo.png")
        assertTrue(png.contentEquals(cache.fileFor(target).readBytes()))
        assertEquals(listOf("flutter_assets/assets/logo.png"), opened)

        val unsafe = listOf("../x", "a/../x", "/abs", "a//b", "a/./b", "a\\b", "file:/x", "", "a/..")
        for (path in unsafe) {
            ArtworkRegistry.publish(listOf(RadioSourceInfo(url = "https://s/", id = "x").also { it.artworkUri = "asset:///$path" }))
            assertNull("path $path", ArtworkRegistry.tokenOf(RadioSourceInfo(url = "https://s/", id = "x").also { it.artworkUri = "asset:///$path" }))
        }
        dir.deleteRecursively()
    }

    @Test
    fun nonWebArtworkIsNeverServed() {
        for (artwork in listOf("file:///etc/hosts", "content://other/x", "ftp://a/b.png", "/data/data/x", "javascript:1", "http://", "https:///x")) {
            ArtworkRegistry.publish(listOf(RadioSourceInfo(url = "https://s/", id = "x", artwork = artwork)))
            assertNull(artwork, ArtworkRegistry.tokenOf(RadioSourceInfo(url = "https://s/", id = "x", artwork = artwork)))
        }
    }

    @Test
    fun nothingIsServedWhenNothingIsPublished() {
        val uri = publish(server.url("/logo.png").toString()).single()
        ArtworkRegistry.clear()
        assertNotFound(uri)
    }
}
