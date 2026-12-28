package red.elevated.phmobile.cast

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The connected device as a Media3 player. The player page, the mini player, the notification and the lock screen control
 * the TV through it with the buttons they already have; the volume keys change the TV's volume. It holds one video at a
 * time, like the app's own player.
 */
@UnstableApi
internal class RemotePlayer(
    looper: Looper,
    /** What is known about a video beyond its media item. */
    private val videoOf: (MediaItem) -> CastVideo?,
) : SimpleBasePlayer(looper) {
    private val handler = Handler(looper)
    private var control: RemoteControl? = null
    private var place: String? = null

    private var item: MediaItem? = null
    private var uid = Any()
    private var prepared = false
    /** The device was given [item]; until then [start] and [wantsPlay] say where and how to begin. */
    private var given = false
    private var start = 0L
    private var wantsPlay = false
    private var repeatMode = Player.REPEAT_MODE_OFF
    private var parameters = PlaybackParameters.DEFAULT
    private var soundOff = false
    private var error: PlaybackException? = null

    /**
     * Connects the player to a device, or takes it away (null). [place] says where that is ("Playing on Living room"): the
     * notification and the lock screen show it in the line below the title.
     */
    fun use(control: RemoteControl?, place: String? = null) {
        handler.removeCallbacks(give)
        this.control = control
        this.place = place
        given = false
        error = null
        control?.setRepeat(repeatMode == Player.REPEAT_MODE_ONE)
        if (prepared && item != null) handler.post(give)
        invalidateState()
    }

    /** The device reported something. */
    fun refresh() = invalidateState()

    /** Begins with what [phone] plays, where it is. */
    fun takeOver(phone: Player) {
        val ended = phone.playbackState == Player.STATE_ENDED
        item = phone.currentMediaItem
        uid = Any()
        start = if (ended) 0 else phone.currentPosition
        wantsPlay = phone.playWhenReady && !ended
        // A player that stands still keeps the last video while the app loads the next one; that is not taken along.
        prepared = phone.playbackState != Player.STATE_IDLE
        soundOff = phone.volume == 0f
        parameters = PlaybackParameters(phone.playbackParameters.speed)
        repeatMode = phone.repeatMode
        control?.setRepeat(repeatMode == Player.REPEAT_MODE_ONE)
        if (prepared && item != null) giveSoon()
        invalidateState()
    }

    /** Puts [phone] where the device is; with [play] it goes on at once if the video was playing. [clear] follows. */
    fun handBack(phone: Player, play: Boolean) {
        val r = remote
        val item = item
        val ended = given && r.phase == Phase.FINISHED
        if (item == null) phone.clearMediaItems()
        else phone.setMediaItem(item, if (ended) 0 else if (given) r.positionAt(now()) else start)
        if (given && r.canSpeed) phone.playbackParameters = PlaybackParameters(r.speed)
        phone.volume = if (soundOff) 0f else 1f
        phone.playWhenReady = play && !ended && if (given) r.playWhenReady else wantsPlay
        if (item != null && prepared) phone.prepare()
    }

    /** Forgets the video. */
    fun clear() {
        handler.removeCallbacks(give)
        item = null
        prepared = false
        given = false
        error = null
        invalidateState()
    }

    // The app sets the video, prepares the player and starts it in three calls; the device is asked once, after the last.
    private val give = Runnable {
        val item = item
        val control = control
        if (item == null || control == null || !prepared) return@Runnable
        val video = videoOf(item)
        if (video == null) {
            fail(CastProblem.CANNOT_PLAY)
        } else {
            control.setSpeed(parameters.speed)
            control.setMuted(soundOff)
            control.load(video, start, wantsPlay)
            given = true
        }
        invalidateState()
    }

    private fun giveSoon() {
        given = false
        error = null
        handler.removeCallbacks(give)
        handler.post(give)
    }

    private fun fail(problem: CastProblem) {
        if (error == null) error = PlaybackException("streaming: $problem", CastException(problem, problem.name), PlaybackException.ERROR_CODE_REMOTE_ERROR)
    }

    private val remote: RemoteState get() = control?.state?.value ?: RemoteState()

    override fun getState(): State {
        val r = remote
        val item = item
        if (given) {
            wantsPlay = r.playWhenReady
            if (r.phase == Phase.FAILED) fail(r.problem ?: CastProblem.CANNOT_PLAY)
        }
        val state = State.Builder()
            .setAvailableCommands(commands(r))
            .setPlayWhenReady(wantsPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(
                when {
                    item == null || !prepared || error != null -> Player.STATE_IDLE
                    !given -> Player.STATE_BUFFERING
                    else -> when (r.phase) {
                        // Stopped over there: it stands ready on the phone in a moment.
                        Phase.PLAYING, Phase.PAUSED, Phase.STOPPED -> Player.STATE_READY
                        Phase.FINISHED -> Player.STATE_ENDED
                        Phase.IDLE, Phase.FAILED -> Player.STATE_IDLE
                        Phase.BUFFERING -> Player.STATE_BUFFERING
                    }
                },
            )
            .setPlayerError(error)
            .setRepeatMode(repeatMode)
            .setPlaybackParameters(if (given) PlaybackParameters(r.speed) else parameters)
            .setVolume(if (if (given) r.muted else soundOff) 0f else 1f)
            .setDeviceInfo(DEVICE)
            .setDeviceVolume(r.volume ?: 0)
            .setIsDeviceMuted(r.deviceMuted)
        if (item != null) {
            val duration = r.durationMs?.takeIf { given } ?: videoOf(item)?.durationMs
            val from = start
            val position = if (given) PositionSupplier { r.positionAt(now()) } else PositionSupplier { from }
            val shown = place?.let { item.mediaMetadata.buildUpon().setArtist(it).build() } ?: item.mediaMetadata
            state.setPlaylist(
                listOf(
                    MediaItemData.Builder(uid).setMediaItem(item).setMediaMetadata(shown)
                        .setDurationUs(duration?.let { it * 1000 } ?: C.TIME_UNSET).setIsSeekable(r.canSeek).build(),
                ),
            )
            state.setCurrentMediaItemIndex(0).setContentPositionMs(position).setContentBufferedPositionMs(position)
        }
        return state.build()
    }

    private fun commands(r: RemoteState): Player.Commands = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TRACKS,
            Player.COMMAND_GET_VOLUME, Player.COMMAND_SET_VOLUME, Player.COMMAND_GET_DEVICE_VOLUME,
        )
        .apply {
            if (r.canSeek) addAll(
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_TO_PREVIOUS,
            )
            if (r.canSpeed) add(Player.COMMAND_SET_SPEED_AND_PITCH)
            if (r.volume != null) addAll(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
        }
        .build()

    // Everything is done at once as far as the player is concerned: [RemoteControl] shows a wish as fulfilled right away.
    private inline fun done(block: () -> Unit): ListenableFuture<*> { block(); return Futures.immediateVoidFuture() }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) = done {
        item = mediaItems.getOrNull(if (startIndex == C.INDEX_UNSET) 0 else startIndex)
        uid = Any()
        start = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        if (item == null) control?.stop() else if (prepared) giveSoon() else { given = false; error = null }
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = done {
        handler.removeCallbacks(give)
        item = null
        given = false
        start = 0
        error = null
        control?.stop()
    }

    override fun handlePrepare() = done {
        if (given && error != null) start = remote.positionAt(now())
        val again = !prepared || error != null
        prepared = true
        if (again && item != null) giveSoon()
    }

    override fun handleStop() = done {
        handler.removeCallbacks(give)
        if (given) start = remote.positionAt(now())
        prepared = false
        given = false
        control?.stop()
    }

    override fun handleRelease() = done { handler.removeCallbacks(give); control = null }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done {
        wantsPlay = playWhenReady
        if (given) control?.play(playWhenReady)
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
        val to = if (positionMs == C.TIME_UNSET) 0 else positionMs
        start = to
        if (given) control?.seek(to)
    }

    override fun handleSetRepeatMode(repeatMode: Int) = done {
        this.repeatMode = repeatMode
        control?.setRepeat(repeatMode == Player.REPEAT_MODE_ONE)
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters) = done {
        parameters = PlaybackParameters(playbackParameters.speed)
        if (given) control?.setSpeed(playbackParameters.speed)
    }

    override fun handleSetVolume(volume: Float, volumeOperationType: Int) = done {
        soundOff = volume == 0f
        if (given) control?.setMuted(soundOff)
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = done { control?.setVolume(deviceVolume) }
    override fun handleIncreaseDeviceVolume(flags: Int) = done { control?.changeVolume(VOLUME_STEP) }
    override fun handleDecreaseDeviceVolume(flags: Int) = done { control?.changeVolume(-VOLUME_STEP) }
    override fun handleSetDeviceMuted(muted: Boolean, flags: Int) = done { control?.setDeviceMuted(muted) }

    private companion object {
        val DEVICE: DeviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build()
        /** One press of a volume key, in percent. */
        const val VOLUME_STEP = 5
    }
}
