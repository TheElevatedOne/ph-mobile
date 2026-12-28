package red.elevated.phmobile.playback

import android.app.PendingIntent
import android.content.Intent
import android.content.res.Resources
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import red.elevated.phmobile.MainActivity
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages

/**
 * Background playback: exposes the app-wide player as a media session, so playback continues with the
 * screen off or the app in the background, with a media notification and lock-screen controls.
 * Media3 starts and stops the foreground state on its own while the player plays.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    /** The media notification's own texts (Media3) follow the app's language. */
    override fun getResources(): Resources = AppLanguages.resources(baseContext, super.getResources())

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, container.playback.publicPlayer).setSessionActivity(open)
            .setBitmapLoader(CacheBitmapLoader(ArtworkLoader(applicationContext, container.imageLoader, container.appScope)))
            .build()
    }

    /**
     * Another app gets the session only when the phone trusts it with what is playing (the system itself, apps with access
     * to the notifications); otherwise any app could ask here for the title. The notification, the lock screen, headsets and
     * Bluetooth do not come this way: they use the system's own session. A button pressed while the service is not running
     * comes here in this app's name.
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session?.takeIf { controllerInfo.isTrusted || controllerInfo.packageName == packageName }

    /** Swiping the app away stops playback unless it is playing in the background on purpose, or on a TV. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        val pb = container.playback
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 || !(pb.settings.backgroundPlayback || pb.cast.isStreaming)) {
            p?.pause()
            pb.cast.disconnect()
            stopSelf()
        }
    }

    override fun onDestroy() {
        // The player belongs to the app container; only the session is released here.
        session?.release()
        session = null
        super.onDestroy()
    }
}
