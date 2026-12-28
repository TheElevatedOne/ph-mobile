package red.elevated.phmobile.cast

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The app's one player: it plays on the phone ([local]) or, while a device is connected, over there. Everything that
 * listens to it and controls it stays as it is when the video moves from one to the other.
 */
@UnstableApi
internal class SwitchPlayer(private val local: Player, private val remote: RemotePlayer) : ForwardingSimpleBasePlayer(local) {
    val isRemote: Boolean get() = player === remote

    /** The device takes over what the phone plays, at the same place. */
    fun toRemote() {
        if (isRemote) return
        remote.takeOver(local)
        player = remote
        local.stop() // after the change, so that nobody sees the video stop
    }

    /** The phone goes on where the device was. Without [play] it only stands ready there and makes no sound. */
    fun toLocal(play: Boolean) {
        if (!isRemote) return
        remote.handBack(local, play)
        player = local
        remote.clear()
    }

    /** The picture on the phone stays connected to the phone's own player all the time. */
    override fun getState(): State {
        val state = super.getState()
        return state.buildUpon().setAvailableCommands(state.availableCommands.buildUpon().add(Player.COMMAND_SET_VIDEO_SURFACE).build()).build()
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        when (videoOutput) {
            is TextureView -> local.setVideoTextureView(videoOutput)
            is SurfaceView -> local.setVideoSurfaceView(videoOutput)
            is SurfaceHolder -> local.setVideoSurfaceHolder(videoOutput)
            is Surface -> local.setVideoSurface(videoOutput)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        when (videoOutput) {
            is TextureView -> local.clearVideoTextureView(videoOutput)
            is SurfaceView -> local.clearVideoSurfaceView(videoOutput)
            is SurfaceHolder -> local.clearVideoSurfaceHolder(videoOutput)
            is Surface -> local.clearVideoSurface(videoOutput)
            else -> local.clearVideoSurface()
        }
        return Futures.immediateVoidFuture()
    }
}
