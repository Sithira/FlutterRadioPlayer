package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.BaseMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.logic.isPlayableUrl
import java.io.IOException

internal class InvalidSourceException : IOException("The source URL is not an absolute http or https URL")

internal fun httpFactoryWith(headers: Map<String, String>): DataSource.Factory {
    val http = DefaultHttpDataSource.Factory()
    if (headers.isEmpty()) return http
    return ResolvingDataSource.Factory(http) { spec -> spec.withAdditionalHeaders(headers) }
}

internal fun trackedDataSourceFactory(context: Context, headers: Map<String, String>, reconnect: ReconnectController): DataSource.Factory =
    reconnect.responses.decorate(
        DefaultDataSource.Factory(context, httpFactoryWith(headers)).setTransferListener(reconnect.transferListener),
    )

/**
 * Builds each item's media source with the headers of the source the item stands for, looked up by
 * media id because playlist and segment requests of an HLS stream carry nothing else to key on.
 * An item whose URL is not playable gets a source that opens no data source and fails when played.
 */
@OptIn(UnstableApi::class)
internal class PerItemMediaSourceFactory(
    private val sourceFor: (mediaId: String) -> RadioSourceInfo?,
    private val dataSourceFactoryFor: (headers: Map<String, String>) -> DataSource.Factory,
    private val delegateFor: (DataSource.Factory) -> MediaSource.Factory = { DefaultMediaSourceFactory(it) },
) : MediaSource.Factory {
    private var drmSessionManagerProvider: DrmSessionManagerProvider? = null
    private var loadErrorHandlingPolicy: LoadErrorHandlingPolicy? = null
    private val delegateTypes by lazy { delegateFor(dataSourceFactoryFor(emptyMap())).supportedTypes }

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val source = sourceFor(mediaItem.mediaId)
        val url = source?.url ?: mediaItem.localConfiguration?.uri?.toString().orEmpty()
        if (!isPlayableUrl(url)) return InvalidSourceMediaSource(mediaItem)
        val delegate = delegateFor(dataSourceFactoryFor(source?.headers.orEmpty()))
        drmSessionManagerProvider?.let(delegate::setDrmSessionManagerProvider)
        loadErrorHandlingPolicy?.let(delegate::setLoadErrorHandlingPolicy)
        return delegate.createMediaSource(mediaItem)
    }

    override fun getSupportedTypes(): IntArray = delegateTypes.copyOf()

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
        this.drmSessionManagerProvider = drmSessionManagerProvider
        return this
    }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
        this.loadErrorHandlingPolicy = loadErrorHandlingPolicy
        return this
    }
}

@OptIn(UnstableApi::class)
private class InvalidSourceMediaSource(private val item: MediaItem) : BaseMediaSource() {
    override fun getMediaItem(): MediaItem = item

    override fun prepareSourceInternal(mediaTransferListener: androidx.media3.datasource.TransferListener?) {
        refreshSourceInfo(SinglePeriodTimeline(C.TIME_UNSET, false, false, false, null, item))
    }

    override fun maybeThrowSourceInfoRefreshError() = Unit

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod = FailingPeriod

    override fun releasePeriod(mediaPeriod: MediaPeriod) = Unit

    override fun releaseSourceInternal() = Unit
}

@OptIn(UnstableApi::class)
private object FailingPeriod : MediaPeriod {
    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) = Unit

    override fun maybeThrowPrepareError() = throw InvalidSourceException()

    override fun getTrackGroups(): TrackGroupArray = TrackGroupArray.EMPTY

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<out SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long = positionUs

    override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) = Unit

    override fun readDiscontinuity(): Long = C.TIME_UNSET

    override fun seekToUs(positionUs: Long): Long = positionUs

    override fun getAdjustedSeekPositionUs(positionUs: Long, seekParameters: SeekParameters): Long = positionUs

    override fun getBufferedPositionUs(): Long = C.TIME_END_OF_SOURCE

    override fun getNextLoadPositionUs(): Long = C.TIME_END_OF_SOURCE

    override fun continueLoading(loadingInfo: LoadingInfo): Boolean = false

    override fun isLoading(): Boolean = false

    override fun reevaluateBuffer(positionUs: Long) = Unit
}
