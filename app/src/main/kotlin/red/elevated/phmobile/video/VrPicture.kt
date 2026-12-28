package red.elevated.phmobile.video

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.Player
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.model.VrFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The picture of a VR video as somebody sees it who stands in the middle of it. [look] is moved by the fingers (the
 * caller's part) and by turning the phone. [headset]: one picture for each eye. [onFailed]: this phone can't draw it.
 */
@Composable
fun VrPicture(player: Player, look: VrLook, headset: Boolean, onFailed: () -> Unit, modifier: Modifier = Modifier) = key(look) {
    val failed by rememberUpdatedState(onFailed)
    var view by remember { mutableStateOf<VrView?>(null) }
    AndroidView(
        factory = { context -> VrView(context, look) { failed() }.also { view = it } },
        update = { it.headset = headset },
        onRelease = { it.close() },
        modifier = modifier,
    )
    view?.let { v ->
        DisposableEffect(player, v) { v.player = player; onDispose { v.player = null } }
        LifecycleResumeEffect(v) { v.followPhone(true); onPauseOrDispose { v.followPhone(false) } }
    }
}

/** A TextureView like the player's other picture: it follows every change of size frame by frame. */
private class VrView(context: Context, private val look: VrLook, private val onFailed: () -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    private var painter: VrPainter? = null
    private val phone = PhoneTurn(context, { display?.rotation ?: Surface.ROTATION_0 }) { painter?.turn = it; painter?.draw() }

    /** What the player draws into. It has to let go of it before it is gone. */
    private var input: Surface? = null
        set(value) {
            field?.let { player?.clearVideoSurface(it) }
            field = value
            show()
        }
    var player: Player? = null
        set(value) {
            input?.let { field?.clearVideoSurface(it) }
            field = value
            show()
        }
    var headset = false
        set(value) { field = value; painter?.headset = value; painter?.draw() }

    init {
        surfaceTextureListener = this
        look.changed = { centered -> if (centered) phone.center(); painter?.draw() }
    }

    private fun show() {
        val p = player ?: return
        p.setVideoSurface(input ?: return)
        // A paused player draws nothing into a new surface before it is asked for the same place again.
        if (!p.isPlaying && p.playbackState != Player.STATE_IDLE) p.seekTo(p.currentPosition)
    }

    fun followPhone(on: Boolean) = if (on) phone.start() else phone.stop()

    fun close() {
        phone.stop()
        look.changed = {}
        end()
    }

    private fun end() {
        input = null
        painter?.close()
        painter = null
    }

    override fun onSurfaceTextureAvailable(window: SurfaceTexture, width: Int, height: Int) {
        val p = VrPainter(window, width, height, look)
        p.headset = headset
        painter = p
        p.open { surface ->
            when {
                painter !== p -> Unit
                surface == null -> onFailed()
                else -> input = surface
            }
        }
    }

    override fun onSurfaceTextureSizeChanged(window: SurfaceTexture, width: Int, height: Int) { painter?.resize(width, height) }
    override fun onSurfaceTextureUpdated(window: SurfaceTexture) = Unit

    /** False: the painter still draws into it and gives it back on its own thread. */
    override fun onSurfaceTextureDestroyed(window: SurfaceTexture): Boolean {
        end()
        return false
    }
}

/** How the phone was turned since the first answer of its sensor, or since [center]. Without such a sensor nothing happens. */
private class PhoneTurn(context: Context, private val rotation: () -> Int, private val onTurn: (FloatArray) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    // The first one knows nothing of north, so magnets and metal don't move the picture.
    private val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private var first: FloatArray? = null
    private val four = FloatArray(4)
    private val held = FloatArray(9)
    private val seen = FloatArray(9)

    fun start() { sensor?.let { sensors?.registerListener(this, it, 10_000) } }
    fun stop() { sensors?.unregisterListener(this) }
    fun center() { first = null }

    override fun onSensorChanged(event: SensorEvent) {
        // Some phones send more numbers than Android's own function takes.
        SensorManager.getRotationMatrixFromVector(held, if (event.values.size > 4) event.values.copyInto(four, 0, 0, 4) else event.values)
        // From the phone's own right and up to those of the screen, however it is turned.
        val (x, y) = when (rotation()) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(held, x, y, seen)
        val start = first ?: seen.copyOf().also { first = it }
        onTurn(VrMath.times(VrMath.back(start), seen))
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}

/** Draws each frame of the video into [window], on a thread of its own. [open] first, [close] last. */
private class VrPainter(private val window: SurfaceTexture, private var width: Int, private var height: Int, private val look: VrLook) {
    private val thread = HandlerThread("vr").apply { start() }
    private val main = Handler(Looper.getMainLooper())
    private val handler = Handler(thread.looper) { paint(); true }
    @Volatile var headset = false
    @Volatile var turn: FloatArray = VrMath.NONE

    private var egl: Egl? = null
    private var program = 0
    private var video: SurfaceTexture? = null
    private var input: Surface? = null
    /** A frame has come that is not on the texture yet. */
    private var fresh = false
    private var begun = false
    private val place = FloatArray(16)
    private val corners = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { it.position(0) }

    /** [ready] gets what the player has to draw into, or null where OpenGL doesn't work; on the main thread. */
    fun open(ready: (Surface?) -> Unit) {
        handler.post {
            val surface = try {
                egl = Egl(window)
                program = program()
                val id = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
                for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_LINEAR)
                for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_CLAMP_TO_EDGE)
                val texture = SurfaceTexture(id).also { video = it }
                texture.setOnFrameAvailableListener({ fresh = true; draw() }, handler)
                Surface(texture).also { input = it }
            } catch (e: RuntimeException) {
                AppLog.w("vr", "OpenGL doesn't work", e)
                null
            }
            main.post { ready(surface) }
        }
    }

    fun draw() { if (!handler.hasMessages(PAINT)) handler.sendEmptyMessage(PAINT) }

    fun resize(width: Int, height: Int) {
        handler.post {
            this.width = width
            this.height = height
            paint()
        }
    }

    fun close() {
        handler.post {
            handler.removeCallbacksAndMessages(null)
            input?.release()
            video?.release()
            egl?.close()
            egl = null
            window.release()
            thread.quitSafely()
        }
    }

    private fun paint() {
        val egl = egl ?: return
        val video = video ?: return
        if (fresh) {
            fresh = false
            begun = true
            video.updateTexImage()
        }
        if (!begun) return
        video.getTransformMatrix(place)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        val corner = GLES20.glGetAttribLocation(program, "corner")
        GLES20.glEnableVertexAttribArray(corner)
        GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glUniformMatrix4fv(uniform("place"), 1, false, place, 0)
        GLES20.glUniformMatrix3fv(uniform("look"), 1, false, VrMath.back(VrMath.times(VrMath.look(look.yaw, look.pitch), turn)), 0)
        GLES20.glUniform1f(uniform("around"), 360f / look.format.degrees)
        val eyes = if (headset) 2 else 1
        val wide = width / eyes
        val (right, up) = VrMath.edges(wide, height, if (headset) HEADSET_FOV else look.fov)
        GLES20.glUniform2f(uniform("edges"), right, up)
        for (eye in 0 until eyes) {
            GLES20.glViewport(eye * wide, 0, wide, height)
            when (look.format.eyes) {
                VrFormat.Eyes.ONE -> GLES20.glUniform4f(uniform("part"), 0f, 0f, 1f, 1f)
                VrFormat.Eyes.LEFT_RIGHT -> GLES20.glUniform4f(uniform("part"), eye * 0.5f, 0f, 0.5f, 1f)
                VrFormat.Eyes.TOP_BOTTOM -> GLES20.glUniform4f(uniform("part"), 0f, eye * 0.5f, 1f, 0.5f)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        egl.show()
    }

    private fun uniform(name: String) = GLES20.glGetUniformLocation(program, name)

    private fun program(): Int {
        val p = GLES20.glCreateProgram()
        for ((type, text) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, text)
            GLES20.glCompileShader(s)
            val ok = IntArray(1).also { GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, it, 0) }[0]
            check(ok != 0) { "shader: ${GLES20.glGetShaderInfoLog(s)}" }
            GLES20.glAttachShader(p, s)
        }
        GLES20.glLinkProgram(p)
        val ok = IntArray(1).also { GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, it, 0) }[0]
        check(ok != 0) { "program: ${GLES20.glGetProgramInfoLog(p)}" }
        return p
    }

    private companion object {
        const val PAINT = 1
        /** What the lenses of a common holder show: a quarter turn. */
        val HEADSET_FOV = (Math.PI / 2).toFloat()

        const val VERTEX = """
            attribute vec2 corner;
            varying vec2 at;
            void main() { at = corner; gl_Position = vec4(corner, 0.0, 1.0); }
        """

        // For every point of the screen: the direction it lies in, and the place in the video that shows this direction.
        // The video holds the angles as they are: from left to right around the viewer, from top to bottom above to below.
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES video;
            uniform mat4 place;
            uniform mat3 look;
            uniform vec2 edges;
            uniform float around;
            uniform vec4 part;
            varying vec2 at;
            const float PI = 3.14159265;
            void main() {
                vec3 d = look * normalize(vec3(at * edges, -1.0));
                float across = atan(d.x, -d.z) / (2.0 * PI) * around + 0.5;
                float down = 0.5 - asin(clamp(d.y, -1.0, 1.0)) / PI;
                if (across < 0.0 || across > 1.0) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }
                vec2 p = part.xy + clamp(vec2(across, down), 0.001, 0.999) * part.zw;
                gl_FragColor = vec4(texture2D(video, (place * vec4(p.x, 1.0 - p.y, 0.0, 1.0)).xy).rgb, 1.0);
            }
        """
    }
}

/** OpenGL that draws into [window]. Everything here belongs to one thread. */
private class Egl(window: SurfaceTexture) {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val surface: EGLSurface

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no EGL" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val wanted = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE)
        EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, IntArray(1), 0)
        val config = checkNotNull(configs[0]) { "no EGL config" }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no EGL context: ${EGL14.eglGetError()}" }
        surface = EGL14.eglCreateWindowSurface(display, config, window, intArrayOf(EGL14.EGL_NONE), 0)
        check(surface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, surface, surface, context)) { "no EGL surface: ${EGL14.eglGetError()}" }
    }

    fun show() { EGL14.eglSwapBuffers(display, surface) }

    fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }
}
