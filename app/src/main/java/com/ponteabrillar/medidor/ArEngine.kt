package com.ponteabrillar.medidor

import android.app.Activity
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import androidx.compose.ui.geometry.Offset
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Camera
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Gestiona la sesión de ARCore (cámara, seguimiento, profundidad) y dibuja el
 * fondo de cámara. Convierte los toques en puntos 3D y proyecta esos puntos a
 * la pantalla para que la interfaz los dibuje encima.
 */
class ArEngine(private val activity: Activity, private val state: MeasureState) :
    GLSurfaceView.Renderer {

    val view: GLSurfaceView = GLSurfaceView(activity).apply {
        preserveEGLContextOnPause = true
        setEGLContextClientVersion(2)
        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }

    @Volatile private var session: Session? = null
    private var userRequestedInstall = true
    @Volatile private var cameraTextureId = 0
    private var firstFrame = true
    private var bgProgram = 0
    private var bgPosAttr = 0
    private var bgTexAttr = 0

    private val quadCoords: FloatBuffer = floatBuffer(8).apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        position(0)
    }
    private val quadTexCoords: FloatBuffer = floatBuffer(8)

    private val projMtx = FloatArray(16)
    private val viewMtx = FloatArray(16)
    private val mvpMtx = FloatArray(16)
    private val inVec = FloatArray(4)
    private val outVec = FloatArray(4)

    init {
        // Se asigna al final para que todos los campos existan antes de dibujar.
        view.setRenderer(this)
    }

    // ---- Ciclo de vida (llamado desde la pantalla según el estado de la Activity) ----

    fun resume() {
        CrashLog.trace(activity, "resume")
        if (session == null) {
            try {
                if (ArCoreApk.getInstance().requestInstall(activity, userRequestedInstall) ==
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED
                ) {
                    userRequestedInstall = false
                    return
                }
                val newSession = Session(activity)
                configure(newSession)
                if (cameraTextureId != 0) newSession.setCameraTextureName(cameraTextureId)
                session = newSession
                CrashLog.trace(activity, "session")
            } catch (e: Throwable) {
                state.error.value = startError(e)
                return
            }
        }
        try {
            session?.resume()
        } catch (e: Throwable) {
            state.error.value = startError(e)
            return
        }
        state.error.value = null
        view.onResume()
    }

    private fun startError(e: Throwable): String =
        "${activity.getString(R.string.error_start)}\n${e.javaClass.simpleName}: ${e.message}"

    fun pause() {
        session?.pause()
        view.onPause()
    }

    fun destroy() {
        session?.close()
        session = null
    }

    private fun configure(s: Session) {
        val config = Config(s).apply {
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
            focusMode = Config.FocusMode.AUTO
            // Profundidad real (LiDAR/ToF o estimada por movimiento) si el dispositivo la admite.
            if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                depthMode = Config.DepthMode.AUTOMATIC
            }
        }
        state.depthSupported.value = s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        s.configure(config)
    }

    // ---- Renderizado (hilo GL) ----

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        CrashLog.trace(activity, "surface")
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        cameraTextureId = tex[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        bgProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        bgPosAttr = GLES20.glGetAttribLocation(bgProgram, "a_Position")
        bgTexAttr = GLES20.glGetAttribLocation(bgProgram, "a_TexCoord")

        session?.setCameraTextureName(cameraTextureId)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        state.viewWidth = width.toFloat()
        state.viewHeight = height.toFloat()
        @Suppress("DEPRECATION")
        val rotation = activity.windowManager.defaultDisplay.rotation
        session?.setDisplayGeometry(rotation, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        val frame: Frame = try {
            s.update()
        } catch (e: Exception) {
            return
        }

        drawCameraBackground(frame)
        if (firstFrame) {
            firstFrame = false
            CrashLog.trace(activity, "frame")
        }

        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        state.trackingOk.value = tracking

        state.scanCount.value = state.scan.count()
        if (tracking && state.recording.value && state.mode.value == Mode.SCAN) {
            collectDepth(frame)
        }

        val taps = state.pollTaps()
        if (tracking) {
            for (tap in taps) {
                hitAt(frame, tap.x, tap.y)?.let { state.addPoint(it) }
            }
            val centerHit = hitAt(frame, state.viewWidth / 2f, state.viewHeight / 2f) != null
            state.surfaceAtCenter.value = centerHit
            state.screenPoints.value = project(camera, state.points.value)
        } else {
            state.surfaceAtCenter.value = false
            state.screenPoints.value = emptyList()
        }
    }

    /**
     * Toma la imagen de profundidad del frame y añade sus puntos (en coordenadas de mundo)
     * al escaneo. Muestrea la imagen para no saturar memoria.
     */
    private fun collectDepth(frame: Frame) {
        val image = try {
            frame.acquireDepthImage16Bits()
        } catch (e: Exception) {
            return // la profundidad aún no está lista en este frame
        }
        try {
            val intr = frame.camera.imageIntrinsics
            val imgW = intr.imageDimensions[0].toFloat()
            val imgH = intr.imageDimensions[1].toFloat()
            // La imagen de profundidad cubre el mismo campo de visión que la cámara, a otra resolución.
            val sx = image.width / imgW
            val sy = image.height / imgH
            val fx = intr.focalLength[0] * sx
            val fy = intr.focalLength[1] * sy
            val cx = intr.principalPoint[0] * sx
            val cy = intr.principalPoint[1] * sy

            val plane = image.planes[0]
            val buf = plane.buffer.order(ByteOrder.LITTLE_ENDIAN)
            val rowStride = plane.rowStride
            val pixStride = plane.pixelStride
            val step = maxOf(1, image.width / 80)
            val pose = frame.camera.pose

            var v = 0
            while (v < image.height) {
                var u = 0
                while (u < image.width) {
                    val mm = buf.getShort(v * rowStride + u * pixStride).toInt() and 0xFFFF
                    if (mm != 0) {
                        val d = mm / 1000f // milímetros a metros
                        if (d in 0.2f..8f) {
                            // Desproyección pinhole; la cámara de ARCore mira hacia -Z.
                            val x = (u - cx) / fx * d
                            val y = -(v - cy) / fy * d
                            val w = pose.transformPoint(floatArrayOf(x, y, -d))
                            state.scan.add(w[0], w[1], w[2])
                        }
                    }
                    u += step
                }
                v += step
            }
        } finally {
            image.close()
        }
    }

    /** Punto 3D bajo el píxel (x, y) sobre un plano o un punto de profundidad. */
    private fun hitAt(frame: Frame, x: Float, y: Float): P3? {
        for (hit in frame.hitTest(x, y)) {
            val valid = when (val t = hit.trackable) {
                is Plane -> t.isPoseInPolygon(hit.hitPose) && t.trackingState == TrackingState.TRACKING
                is DepthPoint -> true
                else -> false
            }
            if (valid) {
                val p = hit.hitPose
                return P3(p.tx(), p.ty(), p.tz())
            }
        }
        return null
    }

    /** Convierte puntos 3D en coordenadas de pantalla (píxeles de la vista). */
    private fun project(camera: Camera, pts: List<P3>): List<Offset?> {
        camera.getProjectionMatrix(projMtx, 0, NEAR, FAR)
        camera.getViewMatrix(viewMtx, 0)
        Matrix.multiplyMM(mvpMtx, 0, projMtx, 0, viewMtx, 0)
        return pts.map { p ->
            inVec[0] = p.x
            inVec[1] = p.y
            inVec[2] = p.z
            inVec[3] = 1f
            Matrix.multiplyMV(outVec, 0, mvpMtx, 0, inVec, 0)
            val w = outVec[3]
            if (w <= 0f) {
                null // detrás de la cámara
            } else {
                Offset(
                    (outVec[0] / w + 1f) * 0.5f * state.viewWidth,
                    (1f - outVec[1] / w) * 0.5f * state.viewHeight
                )
            }
        }
    }

    private fun drawCameraBackground(frame: Frame) {
        if (bgProgram == 0 || cameraTextureId == 0) return
        frame.transformCoordinates2d(
            Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quadCoords,
            Coordinates2d.TEXTURE_NORMALIZED, quadTexCoords
        )
        quadTexCoords.position(0)

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(bgProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glEnableVertexAttribArray(bgPosAttr)
        GLES20.glVertexAttribPointer(bgPosAttr, 2, GLES20.GL_FLOAT, false, 0, quadCoords)
        GLES20.glEnableVertexAttribArray(bgTexAttr)
        GLES20.glVertexAttribPointer(bgTexAttr, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(bgPosAttr)
        GLES20.glDisableVertexAttribArray(bgTexAttr)

        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        fun compile(type: Int, src: String): Int =
            GLES20.glCreateShader(type).also {
                GLES20.glShaderSource(it, src)
                GLES20.glCompileShader(it)
            }

        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, vertexSrc))
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, fragmentSrc))
        GLES20.glLinkProgram(program)
        return program
    }

    private companion object {
        const val NEAR = 0.1f
        const val FAR = 100f

        const val VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
            }
        """

        const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES u_Texture;
            varying vec2 v_TexCoord;
            void main() {
                gl_FragColor = texture2D(u_Texture, v_TexCoord);
            }
        """

        fun floatBuffer(floats: Int): FloatBuffer =
            ByteBuffer.allocateDirect(floats * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
    }
}
