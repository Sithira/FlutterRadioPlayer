package me.sithiramunasinghe.flutter.flutter_radio_player.core.api

public class RestoredPlayer(sources: List<RadioSourceInfo>, public val currentIndex: Int = 0) {
    public val sources: List<RadioSourceInfo> = sources.toList()

    override fun equals(other: Any?): Boolean =
        this === other || other is RestoredPlayer && sources == other.sources && currentIndex == other.currentIndex

    override fun hashCode(): Int = listOf(sources, currentIndex).hashCode()

    override fun toString(): String = "RestoredPlayer(sources=$sources, currentIndex=$currentIndex)"
}
