package me.sithiramunasinghe.flutter.flutter_radio_player.core.logic

import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer

/** `null` for an empty list; a current index outside the list falls back to the first source. */
internal fun normalized(restored: RestoredPlayer): RestoredPlayer? {
    if (restored.sources.isEmpty()) return null
    val index = restored.currentIndex.takeIf { it in restored.sources.indices } ?: 0
    return if (index == restored.currentIndex) restored else RestoredPlayer(restored.sources, index)
}
