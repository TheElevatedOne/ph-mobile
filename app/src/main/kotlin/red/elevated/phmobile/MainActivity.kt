package red.elevated.phmobile

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.playback.PlaybackService
import red.elevated.phmobile.playback.SheetState
import red.elevated.phmobile.ui.AppRoot
import red.elevated.phmobile.ui.theme.PhTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Picture-in-picture: the "mini player outside the app". Follows the app-wide player, on any screen. */
class PipController(private val activity: ComponentActivity) {
    private val _inPip = MutableStateFlow(false)
    val inPip: StateFlow<Boolean> = _inPip.asStateFlow()
    private var enabled = false
    private var autoEnter = false
    private var ratio = Rational(16, 9)
    private var frame: Rect? = null

    fun update(hasVideo: Boolean, playing: Boolean, auto: Boolean, width: Int?, height: Int?) {
        enabled = hasVideo
        autoEnter = hasVideo && playing && auto
        val w = (width ?: 16).coerceAtLeast(1)
        val h = (height ?: 9).coerceAtLeast(1)
        val r = w.toFloat() / h
        // PiP only accepts ratios between 1:2.39 and 2.39:1.
        ratio = when {
            r > 2.39f -> Rational(239, 100)
            r < 1 / 2.39f -> Rational(100, 239)
            else -> Rational(w, h)
        }
        runCatching { activity.setPictureInPictureParams(params()) }
    }

    /** Where the player is in the window: the small window grows out of it instead of appearing somewhere. */
    fun place(player: Rect) {
        if (player == frame) return
        frame = player
        runCatching { activity.setPictureInPictureParams(params()) }
    }

    /** The picture in the middle of the player, without the black beside it. */
    private fun picture(): Rect? {
        val f = frame?.takeUnless { it.isEmpty } ?: return null
        val r = ratio.toFloat()
        val w = minOf(f.width().toFloat(), f.height() * r)
        val left = f.exactCenterX() - w / 2
        val top = f.exactCenterY() - w / r / 2
        return Rect(left.toInt(), top.toInt(), (left + w).toInt(), (top + w / r).toInt())
    }

    fun enter() {
        if (enabled) runCatching { activity.enterPictureInPictureMode(params()) }
    }

    /** Before Android 12 there is no auto-enter: do it when the user leaves while a video plays. */
    fun onUserLeaveHint() {
        if (autoEnter && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enter()
    }

    fun onModeChanged(inPip: Boolean) { _inPip.value = inPip }

    private fun params(): PictureInPictureParams = PictureInPictureParams.Builder().setAspectRatio(ratio).apply {
        picture()?.let(::setSourceRectHint)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setAutoEnterEnabled(autoEnter)
            setSeamlessResizeEnabled(true)
        }
    }.build()
}

val LocalPip = staticCompositionLocalOf<PipController> { error("no PipController") }

class MainActivity : ComponentActivity() {
    private lateinit var pip: PipController
    private val pipListener = Consumer<PictureInPictureModeChangedInfo> { pip.onModeChanged(it.isInPictureInPictureMode) }
    private var controller: ListenableFuture<MediaController>? = null

    /** Android 10–12: the app's own language. A change of it restarts the activity, which then comes through here again. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguages.override(newBase)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppLanguages.refresh(applicationContext)
        // A restarted activity can keep its window, and with it the direction of the language it had before.
        window.decorView.layoutDirection = resources.configuration.layoutDirection
        lifecycleScope.launch { AppLanguages.changes.collect { recreate() } }
        pip = PipController(this)
        addOnPictureInPictureModeChangedListener(pipListener)
        val c = container
        if (intent?.getBooleanExtra("demo", false) == true) c.enableDemo()
        if (savedInstanceState == null) { handleIntent(intent); red.elevated.phmobile.ui.web.WebCookies.cleanUp(applicationContext) }
        red.elevated.phmobile.privacy.Disguise.applyTaskDescription(this)
        val pb = c.playback

        // App lock: pause playback when it locks; keep the recent-apps card blank while a lock is set (Android 13+).
        lifecycleScope.launch { c.lock.locked.collect { if (it) pb.pauseHere() } }
        lifecycleScope.launch {
            combine(c.lock.config, c.settings.settings) { cfg, s -> (cfg != null) to s.blockScreenshots }.collect { (locked, block) ->
                if (block) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!locked && !block)
            }
        }

        // Keep PiP params in sync with what is playing.
        lifecycleScope.launch {
            combine(pb.now, pb.sheet, pb.playingHere, c.settings.settings) { now, sheet, isPlaying, s ->
                pip.update(sheet != SheetState.HIDDEN, isPlaying, s.autoPip, now.detail?.width, now.detail?.height)
            }.collect {}
        }

        // The intro plays on a cold start from the launcher only (not after rotation, from a shared link or a
        // notification), never while the app is disguised, and not with animations turned off system-wide.
        val introWanted = savedInstanceState == null && intent?.action == android.content.Intent.ACTION_MAIN &&
            !red.elevated.phmobile.privacy.Disguise.isDisguised(this) &&
            android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        setContent {
            var introDone by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(!introWanted) }
            val settings by c.settings.settings.collectAsState(initial = null)
            val s = settings ?: return@setContent // wait for DataStore so the age gate never flashes
            val locked by c.lock.locked.collectAsState()
            // On a cold start the app underneath isn't built until it's unlocked (the lock comes before the age gate);
            // when it locks again later, the lock screen covers the app so its place is kept.
            var opened by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(!locked) }
            if (!locked) opened = true
            // Status and navigation bar icons follow the app's theme, not the phone's: a dark app on a phone in
            // light mode would otherwise get dark icons on its dark background.
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val lightTheme = s.theme == red.elevated.phmobile.data.ThemeMode.LIGHT || (s.theme == red.elevated.phmobile.data.ThemeMode.SYSTEM && !systemDark)
            androidx.compose.runtime.LaunchedEffect(lightTheme) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (lightTheme) androidx.activity.SystemBarStyle.light(clear, clear) else androidx.activity.SystemBarStyle.dark(clear)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            PhTheme(s.theme, s.accent, s.accentOutline, s.uiStyle, s.wallpaperColors) {
                CompositionLocalProvider(LocalPip provides pip) {
                    androidx.compose.foundation.layout.Box {
                        if (opened) AppRoot(s, onLeave = { finish() })
                        if (locked) red.elevated.phmobile.privacy.LockScreen()
                        if (!introDone && s.introAnimation) red.elevated.phmobile.ui.IntroAnimation(onDone = { introDone = true })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Site links from other apps and taps on download notifications. */
    private fun handleIntent(intent: android.content.Intent?) {
        intent ?: return
        val c = container
        DebugHooks.page(intent)?.let { c.pendingOpen.value = red.elevated.phmobile.ui.PendingOpen.Page(it) }
        when (intent.action) {
            android.content.Intent.ACTION_VIEW -> {
                val url = intent.dataString ?: return
                c.pendingOpen.value = red.elevated.phmobile.extractor.SiteLinks.parse(url)?.let { red.elevated.phmobile.ui.PendingOpen.Link(it) }
                    ?: red.elevated.phmobile.ui.PendingOpen.Unsupported(url)
            }
            red.elevated.phmobile.data.DownloadNotifications.ACTION_OPEN_DOWNLOADS -> {
                c.pendingOpen.value = red.elevated.phmobile.ui.PendingOpen.Downloads(intent.getStringExtra(red.elevated.phmobile.data.DownloadNotifications.EXTRA_PLAY))
                // A finished photo or GIF opens at once.
                intent.getStringExtra(red.elevated.phmobile.data.DownloadNotifications.EXTRA_SHOW)?.let(c.downloads::show)
            }
            red.elevated.phmobile.data.NewVideos.ACTION_OPEN -> c.pendingOpen.value = red.elevated.phmobile.ui.PendingOpen.Subscriptions
        }
    }

    override fun onStart() {
        super.onStart()
        container.lock.onForeground()
        container.vpn.resume()
        // Binding a controller starts the media session service: background playback + notification.
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            // Covered by another app's screen inside this task (a picker or the share sheet the app opened)?
            val top = runCatching {
                getSystemService(android.app.ActivityManager::class.java).appTasks.firstOrNull { it.taskInfo?.taskId == taskId }?.taskInfo?.topActivity
            }.getOrNull()
            container.lock.onBackground(overOwnScreen = top != null && top.packageName != packageName)
        }
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.onUserLeaveHint()
    }

    override fun onDestroy() {
        removeOnPictureInPictureModeChangedListener(pipListener)
        super.onDestroy()
    }
}
