package red.elevated.phmobile.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The app's player as the notification, the lock screen, headsets and cars see it: title, uploader and picture of the
 * video, but neither its key nor its address. While it is [secret] they only learn that a video is playing.
 *
 * The player holds one video at a time, so "next" and "previous" are the app's own: the playlist or the suggestions.
 */
@UnstableApi
internal class PublicPlayer(
    player: Player,
    /** What a secret video is called. */
    private val neutralTitle: () -> String,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
) : ForwardingSimpleBasePlayer(player) {
    /** Everybody who holds the phone can read the lock screen, so it says nothing in privacy mode and with an app lock. */
    var secret = false
        set(value) {
            if (field == value) return
            field = value
            invalidateState()
        }

    override fun getState(): State {
        val state = super.getState()
        val shown = if (secret) neutral(state) else state.currentMetadata
        val item = MediaItem.Builder().setMediaMetadata(shown).build()
        return state.buildUpon()
            .setAvailableCommands(state.availableCommands.buildUpon().addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).build())
            .setPlaylist(state.playlist.map { it.buildUpon().setMediaItem(item).setMediaMetadata(shown).setManifest(null).build() })
            .build()
    }

    /** The line below the title may stay when it names the TV. */
    private fun neutral(state: State): MediaMetadata = MediaMetadata.Builder().setTitle(neutralTitle())
        .setArtist(state.currentMetadata.artist.takeIf { state.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE }).build()

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> onNext()
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> onPrevious()
            else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
        return Futures.immediateVoidFuture()
    }
}
