package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class NotificationIconTest {
    private val bundled = 7
    private val resources = mapOf("drawable" to mapOf("station" to 1, "both" to 2), "mipmap" to mapOf("launcher" to 3, "both" to 4))

    private fun resolve(name: String?) =
        resolveIconResource(name, { n, type -> resources[type]?.get(n) ?: 0 }, bundled)

    @Test
    fun aDrawableWinsOverAMipmapOfTheSameName() = assertEquals(2, resolve("both"))

    @Test
    fun aMipmapIsUsedWhenNoDrawableHasTheName() = assertEquals(3, resolve("launcher"))

    @Test
    fun aDrawableIsFoundByName() = assertEquals(1, resolve("station"))

    @Test
    fun anUnknownNameFallsBackToTheBundledIcon() = assertEquals(bundled, resolve("missing"))

    @Test
    fun noNameOrABlankNameUsesTheBundledIcon() {
        assertEquals(bundled, resolve(null))
        assertEquals(bundled, resolve(""))
        assertEquals(bundled, resolve("  "))
    }
}
