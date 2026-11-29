package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import java.net.URI

private const val ASSET_PREFIX = "asset:///"
private const val MAX_ASSET_PATH_LENGTH = 512

internal sealed class ArtworkTarget(val key: String) {
    class Remote(val url: String) : ArtworkTarget("remote:$url")
    class Asset(val path: String) : ArtworkTarget("asset:$path")
}

internal fun artworkTargetOf(source: RadioSourceInfo): ArtworkTarget? {
    val candidate = source.artworkUri ?: source.artwork ?: return null
    return when {
        candidate.startsWith(ASSET_PREFIX) -> candidate.removePrefix(ASSET_PREFIX).takeIf(::isSafeAssetPath)?.let(ArtworkTarget::Asset)
        candidate.startsWith("http://") || candidate.startsWith("https://") -> candidate.takeIf(::isWebUrl)?.let(ArtworkTarget::Remote)
        else -> null
    }
}

internal fun isSafeAssetPath(path: String): Boolean =
    path.isNotEmpty() && path.length <= MAX_ASSET_PATH_LENGTH && !path.startsWith("/") &&
        path.none { it == '\\' || it == ':' || it == '\u0000' } &&
        path.split('/').none { it.isEmpty() || it == "." || it == ".." }

private fun isWebUrl(url: String): Boolean = try {
    val uri = URI(url)
    (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty()
} catch (_: java.net.URISyntaxException) {
    false
}
