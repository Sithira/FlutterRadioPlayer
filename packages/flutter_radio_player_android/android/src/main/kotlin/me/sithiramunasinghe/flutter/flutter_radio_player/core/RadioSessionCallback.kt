package me.sithiramunasinghe.flutter.flutter_radio_player.core

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Media3 turns an intent sent to the exported service into a custom command from its notification controller,
 * which shares our package and uid, so only [isEngine] controllers may run custom commands. The car check is a
 * package-name feature switch, not access control, which is why cars get a fixed command set and no media items.
 */
internal class RadioSessionCallback(
    private val ownPackage: String,
    private val ownUid: Int,
    private val carSupport: Boolean,
    private val host: Host,
) : MediaLibrarySession.Callback {

    interface Host {
        fun setSources(args: Bundle): SessionResult
        fun setOptions(args: Bundle): SessionResult
        fun stateBundle(): Bundle
    }

    fun isOwnApp(controller: ControllerInfo): Boolean =
        controller.packageName == ownPackage && controller.uid == ownUid

    fun isEngine(session: MediaSession, controller: ControllerInfo): Boolean =
        isOwnApp(controller) && !session.isMediaNotificationController(controller)

    private fun isCar(session: MediaSession, controller: ControllerInfo): Boolean =
        carSupport && (session.isAutoCompanionController(controller) || session.isAutomotiveController(controller))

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

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> = Futures.immediateFailedFuture(UnsupportedOperationException())

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: ControllerInfo,
        isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
        Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET))

    private companion object {
        val CAR_PLAYER_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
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
