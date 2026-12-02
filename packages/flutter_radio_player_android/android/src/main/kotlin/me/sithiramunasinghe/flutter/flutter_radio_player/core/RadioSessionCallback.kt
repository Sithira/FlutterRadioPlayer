package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RadioSourceInfo
import me.sithiramunasinghe.flutter.flutter_radio_player.core.api.RestoredPlayer

/**
 * Media3 turns an intent sent to the exported service into a custom command from its notification controller,
 * which shares our package and uid, so only [isEngine] controllers may run custom commands. The car check is a
 * package-name feature switch, not access control, which is why cars get a fixed command set.
 *
 * Browsing and tap-to-play are open to engines and opted-in cars only. The notification controller and system UI
 * only need transport commands, so they get no library access. A tap is resolved by media id against the service's
 * own source list; the url, request metadata and search query of a request are never read.
 */
internal class RadioSessionCallback(
    private val ownPackage: String,
    private val ownUid: Int,
    private val carSupport: Boolean,
    private val host: Host,
    private val tree: BrowseTree,
) : MediaLibrarySession.Callback {

    interface Host {
        fun setSources(args: Bundle): SessionResult
        fun setOptions(args: Bundle): SessionResult
        fun stateBundle(): Bundle
        fun entries(): List<Entry>
        fun queue(): List<MediaItem>
        fun currentIndex(): Int
        fun restored(): RestoredPlayer?
        fun publishArtwork(sources: List<RadioSourceInfo>)
        fun adopt(sources: List<RadioSourceInfo>): List<MediaItem>
    }

    fun isOwnApp(controller: ControllerInfo): Boolean =
        controller.packageName == ownPackage && controller.uid == ownUid

    fun isEngine(session: MediaSession, controller: ControllerInfo): Boolean =
        isOwnApp(controller) && !session.isMediaNotificationController(controller)

    private fun isCar(session: MediaSession, controller: ControllerInfo): Boolean =
        carSupport && (session.isAutoCompanionController(controller) || session.isAutomotiveController(controller))

    private fun canBrowse(session: MediaSession, controller: ControllerInfo): Boolean =
        isEngine(session, controller) || isCar(session, controller)

    override fun onConnectAsync(
        session: MediaSession,
        controller: ControllerInfo,
    ): ListenableFuture<MediaSession.ConnectionResult> = Futures.immediateFuture(connect(session, controller))

    private fun connect(session: MediaSession, controller: ControllerInfo): MediaSession.ConnectionResult = when {
        isEngine(session, controller) -> accept(
            session,
            controller,
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(Wire.SET_SOURCES, Bundle.EMPTY))
                .add(SessionCommand(Wire.SET_OPTIONS, Bundle.EMPTY))
                .build(),
        )
        isOwnApp(controller) -> accept(
            session,
            controller,
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
        )
        isCar(session, controller) -> accept(
            session,
            controller,
            CAR_PLAYER_COMMANDS,
            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
        )
        else -> super.onConnect(session, controller)
    }

    private fun accept(
        session: MediaSession,
        controller: ControllerInfo,
        playerCommands: Player.Commands,
        sessionCommands: SessionCommands,
    ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
        .setAvailablePlayerCommands(playerCommands)
        .setAvailableSessionCommands(sessionCommands)
        .build()

    override fun onPostConnect(session: MediaSession, controller: ControllerInfo) {
        if (isEngine(session, controller)) session.setSessionExtras(controller, host.stateBundle())
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        val result = when {
            !isEngine(session, controller) -> SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED)
            customCommand.customAction == Wire.SET_SOURCES -> host.setSources(args)
            customCommand.customAction == Wire.SET_OPTIONS -> host.setOptions(args)
            else -> SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED)
        }
        return Futures.immediateFuture(result)
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
        if (canBrowse(session, browser)) LibraryResult.ofItem(tree.root(), params) else denied(),
    )

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
        when {
            !canBrowse(session, browser) -> denied()
            else -> tree.item(mediaId, sources())?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        },
    )

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = Futures.immediateFuture(
        when {
            !canBrowse(session, browser) -> denied()
            page < 0 || pageSize <= 0 -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            else -> tree.children(parentId, sources())
                ?.let { LibraryResult.ofItemList(ImmutableList.copyOf(pageOf(it, page, pageSize)), params) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        },
    )

    override fun onSubscribe(
        session: MediaLibrarySession,
        browser: ControllerInfo,
        parentId: String,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> = Futures.immediateFuture(
        when {
            !canBrowse(session, browser) -> denied()
            tree.children(parentId, emptyList()) == null -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            else -> LibraryResult.ofVoid()
        },
    )

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        if (!canBrowse(mediaSession, controller)) return Futures.immediateFailedFuture(SecurityException())
        val live = host.entries().map { it.source }
        val sources = live.ifEmpty { host.restored()?.sources.orEmpty() }
        val index = mediaItems.firstNotNullOfOrNull { tree.indexOf(it.mediaId, sources) }
            ?: return Futures.immediateFailedFuture(IllegalArgumentException("unknown media id"))
        val queue = if (live.isEmpty()) host.adopt(sources) else host.queue()
        return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(queue, index, C.TIME_UNSET))
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> = Futures.immediateFailedFuture(UnsupportedOperationException())

    private fun pageOf(items: List<MediaItem>, page: Int, pageSize: Int): List<MediaItem> {
        val from = (page.toLong() * pageSize).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(from, items.size).take(pageSize)
    }

    private fun sources(): List<RadioSourceInfo> {
        val live = host.entries().map { it.source }
        if (live.isNotEmpty()) return live
        return host.restored()?.sources.orEmpty().also(host::publishArtwork)
    }

    private fun <T : Any> denied(): LibraryResult<T> = LibraryResult.ofError<T>(SessionError.ERROR_PERMISSION_DENIED)

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = Futures.immediateFuture(resumption(isForPlayback))

    /*
     * The controller is not checked: a media button reaches the service as a controller of any app, and the
     * host decides who can resume by registering a provider. A resume that is not for playback only describes
     * the list and leaves the player untouched.
     */
    private fun resumption(isForPlayback: Boolean): MediaSession.MediaItemsWithStartPosition {
        if (!isForPlayback) {
            val live = host.entries().map { it.source }
            if (live.isNotEmpty()) {
                return MediaSession.MediaItemsWithStartPosition(tree.resumptionItems(live), host.currentIndex(), C.TIME_UNSET)
            }
            val restored = host.restored() ?: return NOTHING_TO_RESUME
            return MediaSession.MediaItemsWithStartPosition(tree.resumptionItems(restored.sources), restored.currentIndex, C.TIME_UNSET)
        }
        val restored = host.restored() ?: return NOTHING_TO_RESUME
        return MediaSession.MediaItemsWithStartPosition(host.adopt(restored.sources), restored.currentIndex, C.TIME_UNSET)
    }

    private companion object {
        val NOTHING_TO_RESUME = MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)

        val CAR_PLAYER_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_AUDIO_ATTRIBUTES,
                Player.COMMAND_GET_VOLUME,
            )
            .build()
    }
}
