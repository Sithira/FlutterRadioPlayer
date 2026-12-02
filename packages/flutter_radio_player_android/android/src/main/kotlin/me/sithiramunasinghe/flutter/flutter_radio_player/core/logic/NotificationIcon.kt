package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

internal fun resolveIconResource(name: String?, lookup: (name: String, type: String) -> Int, bundled: Int): Int {
    if (name.isNullOrBlank()) return bundled
    return listOf("drawable", "mipmap").firstNotNullOfOrNull { type -> lookup(name, type).takeIf { it != 0 } } ?: bundled
}
