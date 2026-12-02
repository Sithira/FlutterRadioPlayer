package me.sithiramunasinghe.flutter.flutter_radio_player.core

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.ArtworkTarget
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.artworkTargetOf
import java.security.SecureRandom

/**
 * Maps the opaque ids in artwork URIs to what the provider may read. The provider is created by the system
 * in the app process, so this is the one channel from the service to it. An id is a random capability: it
 * never encodes a URL or a path, and a caller cannot make the provider read anything that is not listed here.
 */
internal object ArtworkRegistry {
    private class Snapshot(val tokenByKey: Map<String, String>, val targetByToken: Map<String, ArtworkTarget>)

    @Volatile
    private var snapshot = Snapshot(emptyMap(), emptyMap())
    private val random = SecureRandom()

    fun publish(sources: List<RadioSourceInfo>) {
        val previous = snapshot.tokenByKey
        val targets = sources.mapNotNull(::artworkTargetOf).distinctBy { it.key }
        val tokenByKey = targets.associate { it.key to (previous[it.key] ?: newToken()) }
        snapshot = Snapshot(tokenByKey, targets.associateBy { tokenByKey.getValue(it.key) })
    }

    fun tokenOf(source: RadioSourceInfo): String? = artworkTargetOf(source)?.let { snapshot.tokenByKey[it.key] }

    fun resolve(token: String): ArtworkTarget? = snapshot.targetByToken[token]

    fun clear() {
        snapshot = Snapshot(emptyMap(), emptyMap())
    }

    private fun newToken(): String = ByteArray(TOKEN_BYTES).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    const val TOKEN_BYTES = 16
}
