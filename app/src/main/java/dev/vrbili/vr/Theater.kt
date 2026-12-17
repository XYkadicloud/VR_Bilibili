package dev.vrbili.vr

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import com.google.cardboard.sdk.CardboardView
import com.google.cardboard.sdk.HeadTransform
import com.google.cardboard.sdk.Viewport
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * UI and video are independent textures. The UI stays on a forward-facing panel while the
 * video can occupy a flat screen, hemisphere or full sphere.
 *
 * The copied UI frames are double-buffered. [submit] returns only after the input bitmap has
 * been copied, and the GL thread holds the same lock while uploading a frame.
 */
class Theater(
    private val activity: Activity,
    private val onSurface: (Surface?) -> Unit,
    private val onAim: (Float, Float) -> Unit,
) : CardboardView(activity) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val glRenderer = TheaterRenderer(activity, this)
    private val uiLock = Any()
    private val bitmapA = Bitmap.createBitmap(UI_WIDTH, UI_HEIGHT, Bitmap.Config.ARGB_8888)
    private val bitmapB = Bitmap.createBitmap(UI_WIDTH, UI_HEIGHT, Bitmap.Config.ARGB_8888)
    private val canvasA = Canvas(bitmapA)
    private val canvasB = Canvas(bitmapB)
    private var frontBitmap = bitmapA
    @Volatile private var uiDirty = true
    @Volatile private var requestedCursor = -1f
    @Volatile private var requestedVideoRect: RectF? = null
    @Volatile private var requestedVideoMode = RenderVideoMode()
    @Volatile private var requestedEnvironment = TheaterEnvironment.VIRTUAL_CINEMA
    private var requestedBackgroundKeying = false // Protected by uiLock along with frontBitmap.
    @Volatile private var started = false
    @Volatile private var disposed = false
    private val aimPending = AtomicBoolean(false)
    @Volatile private var latestAimX = -1f
    @Volatile private var latestAimY = -1f
    private var lastSentAimX = Float.NaN
    private var lastSentAimY = Float.NaN
    @Volatile private var monoFallback = false
    private val copyPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        // From OpenNOW-VR r11 VrTheaterView. Promote once before attachment, so the
        // window backing our Compose panel can be sampled separately via PixelCopy.
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child is SurfaceView) {
                child.isFocusable = false
                child.isFocusableInTouchMode = false
                child.setZOrderOnTop(true)
            }
        }
        // CardboardView includes an optional touch/QR overlay. The app uses its own UI and gaze.
        hideSdkOverlay()
        setRenderer(glRenderer)
        isFocusable = false
        setKeepScreenOn(true)
    }

    /** Resume the Cardboard tracker and renderer. Phones without a gyroscope use a safe mono view. */
    fun start() = onMain {
        if (disposed || started) return@onMain
        val manager = activity.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        monoFallback = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) == null
        setStereoRenderMode(!monoFallback)
        hideSdkOverlay()
        started = true
        onResume()
    }

    /** Pause head tracking and GL work. Call from Activity.onPause(). */
    fun pause() = onMain {
        if (!started || disposed) return@onMain
        started = false
        onPause()
    }

    /** Release Cardboard resources and the ExoPlayer output Surface. Call once from onDestroy(). */
    fun dispose() = onMain {
        if (disposed) return@onMain
        disposed = true
        shutdownCalled()
        if (isGlViewAttached) {
            // Queue cleanup before pausing so all SurfaceTexture calls stay on the GL owner thread.
            queueEvent { glRenderer.releaseGlResources() }
            started = false
            onPause()
        } else {
            glRenderer.releaseDetachedResources()
        }
        onDestroy()
        bitmapA.recycle()
        bitmapB.recycle()
        postSurface(null)
    }

    /** Set the view's center orientation as the new forward direction. */
    fun recenter() {
        if (!disposed) queueEvent { glRenderer.recenter() }
    }

    /** Copy an ARGB UI frame. [keyBackground] removes the opaque theme background in panoramas. */
    fun submit(bitmap: Bitmap, keyBackground: Boolean = false) {
        if (disposed || bitmap.isRecycled) return
        synchronized(uiLock) {
            if (disposed) return
            val back = if (frontBitmap === bitmapA) bitmapB else bitmapA
            val canvas = if (back === bitmapA) canvasA else canvasB
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            canvas.drawBitmap(bitmap, null, RectF(0f, 0f, UI_WIDTH.toFloat(), UI_HEIGHT.toFloat()), copyPaint)
            frontBitmap = back
            requestedBackgroundKeying = keyBackground
            uiDirty = true
        }
    }

    /** Set the flat-screen bounds in the same 1440x900 space as [submit]. Pass null to hide video. */
    fun videoRect(rect: RectF?) {
        requestedVideoRect = rect?.let { RectF(it) }
    }

    /** Select flat cinema, 180-degree panorama, or 360-degree panorama projection. */
    fun videoProjection(projection: VideoProjection) {
        requestedVideoMode = requestedVideoMode.copy(projection = projection)
    }

    /** Select a monoscopic, side-by-side, or top-bottom stereoscopic source layout. */
    fun stereoLayout(layout: VideoStereoLayout) {
        requestedVideoMode = requestedVideoMode.copy(stereoLayout = layout)
    }

    /** Change the backdrop behind the flat screen. Panorama projections render their video sphere. */
    fun environment(environment: TheaterEnvironment) {
        requestedEnvironment = environment
    }

    /** Set projection and eye packing together after reading the source video's format. */
    fun videoMode(projection: VideoProjection, stereoLayout: VideoStereoLayout) {
        requestedVideoMode = RenderVideoMode(projection, stereoLayout)
    }

    /** -1 hides the reticle, 0 shows a small aiming mark, and 0.01..1 shows dwell progress. */
    fun cursor(progress: Float) {
        requestedCursor = when {
            !progress.isFinite() || progress < 0f -> -1f
            progress == 0f -> 0f
            else -> progress.coerceIn(0.01f, 1f)
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post { action() }
    }

    private fun hideSdkOverlay() {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child !is SurfaceView) child.visibility = GONE
        }
    }

    private fun postSurface(surface: Surface?) {
        mainHandler.post {
            if (surface != null && disposed) {
                surface.release()
            } else {
                runCatching { onSurface(surface) }
                    .onFailure { Log.w(TAG, "Surface callback failed", it) }
            }
        }
    }

    private fun publishAim(x: Float, y: Float) {
        latestAimX = x
        latestAimY = y
        if (!aimPending.compareAndSet(false, true)) return
        mainHandler.post {
            aimPending.set(false)
            if (disposed) return@post
            val currentX = latestAimX
            val currentY = latestAimY
            if (!lastSentAimX.isFinite() || !lastSentAimY.isFinite() ||
                kotlin.math.abs(currentX - lastSentAimX) > 1f ||
                kotlin.math.abs(currentY - lastSentAimY) > 1f
            ) {
                lastSentAimX = currentX
                lastSentAimY = currentY
                runCatching { onAim(currentX, currentY) }
                    .onFailure { Log.w(TAG, "Aim callback failed", it) }
            }
        }
    }

    private inner class TheaterRenderer(private val host: Activity, private val view: Theater) :
        CardboardView.Renderer {
        private var uiTexture = 0
        private var videoTexture = 0
        private var uiProgram = 0
        private var videoProgram = 0
        private var colorProgram = 0
        private var surfaceTexture: SurfaceTexture? = null
        private var surface: Surface? = null
        private val frameAvailable = AtomicBoolean(false)
        private val currentQuaternion = FloatArray(4)
        private val viewMatrix = FloatArray(16)
        private val mvp = FloatArray(16)
        private val panoramaMvp = FloatArray(16)
        private val panoramaView = FloatArray(16)
        private val inverseView = FloatArray(16)
        private val ray = FloatArray(4)
        private val textureMatrix = FloatArray(16)
        private val eyeUvMatrix = FloatArray(16)
        private val videoUvMatrix = FloatArray(16)
        private val uvIdentity = FloatArray(16)
        private val positions = floatBuffer(12)
        private val texCoords = floatBuffer(8)
        private val reticleVertices = floatBuffer((RETICLE_SEGMENTS + 1) * 3)
        private val panorama180 by lazy(LazyThreadSafetyMode.NONE) { buildPanoramaMesh(180f) }
        private val panorama360 by lazy(LazyThreadSafetyMode.NONE) { buildPanoramaMesh(360f) }
        private val roomWall by lazy(LazyThreadSafetyMode.NONE) { buildRoomWall() }
        private val roomFloor by lazy(LazyThreadSafetyMode.NONE) { buildRoomCap(y = ROOM_FLOOR_Y) }
        private val roomCeiling by lazy(LazyThreadSafetyMode.NONE) { buildRoomCap(y = ROOM_CEILING_Y) }
        private val roomSeats by lazy(LazyThreadSafetyMode.NONE) { buildCinemaSeats() }
        private val roomLights by lazy(LazyThreadSafetyMode.NONE) {
            listOf(buildWallRibbon(-0.57f, -0.54f), buildWallRibbon(0.54f, 0.57f))
        }
        private val aimThrottle = AtomicBoolean(false)
        private val framePose = VrFramePose()
        private var frameVideoMode = RenderVideoMode()
        private var frameEnvironment = TheaterEnvironment.VIRTUAL_CINEMA
        private var frameVideoRect: RectF? = null
        private var frameBackgroundKeying = false
        @Volatile private var released = false
        private var uiUploaded = false
        private var hasVideoFrame = false

        override fun onSurfaceCreated(config: EGLConfig?) {
            if (released) return
            // A lost EGL context invalidates the texture name used by the old SurfaceTexture.
            // Release the Java-side output before binding a fresh OES texture to this context.
            releaseVideoOutput(notifyPlayer = true, deleteTexture = false)
            GLES20.glClearColor(0.015f, 0.018f, 0.024f, 1f)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            Matrix.setIdentityM(uvIdentity, 0)
            uiProgram = VrGlProgram.createProgram(VERTEX_SHADER, TEXTURE_SHADER)
            colorProgram = VrGlProgram.createProgram(VERTEX_SHADER, COLOR_SHADER)
            videoProgram = runCatching { VrGlProgram.createProgram(VERTEX_SHADER, OES_SHADER) }
                .onFailure { Log.e(TAG, "External texture shader unavailable", it) }
                .getOrDefault(0)
            uiTexture = makeTexture(GLES20.GL_TEXTURE_2D)
            uiUploaded = false
            createVideoOutput()
        }

        override fun onSurfaceChanged(width: Int, height: Int) = Unit

        override fun onNewFrame(headTransform: HeadTransform) {
            // Keep source format identical in both eyes even if UI settings change mid-frame.
            frameVideoMode = view.requestedVideoMode
            frameEnvironment = view.requestedEnvironment
            frameVideoRect = view.requestedVideoRect
            videoFrameUpdate()
            uploadUiIfNeeded()
            headTransform.getQuaternion(currentQuaternion, 0)
            framePose.beginFrame(
                sample = currentQuaternion,
                displayRotation = host.windowManager.defaultDisplay.rotation,
                tracking = !monoFallback,
                sensitivity = 1f,
            )
            framePose.view.copyInto(viewMatrix)
            if (!Matrix.invertM(inverseView, 0, viewMatrix, 0)) {
                Matrix.setIdentityM(inverseView, 0)
            }
            Matrix.multiplyMV(ray, 0, inverseView, 0, FORWARD, 0)
            val dz = ray[2]
            val aimX: Float
            val aimY: Float
            if (dz < -0.03f) {
                val distance = SCREEN_DISTANCE / -dz
                val worldX = ray[0] * distance
                val worldY = ray[1] * distance
                aimX = ((worldX / SCREEN_WIDTH) + 0.5f) * UI_WIDTH
                aimY = (0.5f - (worldY / SCREEN_HEIGHT)) * UI_HEIGHT
            } else {
                aimX = -UI_WIDTH.toFloat()
                aimY = -UI_HEIGHT.toFloat()
            }
            if (!aimThrottle.getAndSet(true)) {
                view.publishAim(aimX, aimY)
                mainHandler.postDelayed({ aimThrottle.set(false) }, 24L)
            }
        }

        override fun onDrawEye(eye: CardboardView.Eye) {
            if (released) return
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            eye.applyHeadView(viewMatrix)
            val projectionMatrix = eye.getPerspective(NEAR, FAR)
            Matrix.multiplyMM(mvp, 0, projectionMatrix, 0, eye.getEyeView(), 0)

            if (frameVideoMode.projection == VideoProjection.CINEMA &&
                frameEnvironment == TheaterEnvironment.VIRTUAL_CINEMA
            ) {
                drawVirtualCinema()
            }

            val projection = frameVideoMode.projection
            val rect = frameVideoRect
            if (rect != null && hasVideoFrame && videoProgram != 0) {
                when (projection) {
                    VideoProjection.CINEMA -> {
                        setRectVertices(rect)
                        drawVideo(eye, positions, texCoords, 4, GLES20.GL_TRIANGLE_STRIP)
                    }
                    VideoProjection.PANORAMA_180, VideoProjection.PANORAMA_360 -> {
                        val mesh = if (projection == VideoProjection.PANORAMA_180) panorama180 else panorama360
                        // Equirectangular imagery is captured around the viewer, so do not add
                        // geometric parallax from Cardboard's physical eye translation.
                        eye.eyeView.copyInto(panoramaView)
                        panoramaView[12] = 0f
                        panoramaView[13] = 0f
                        panoramaView[14] = 0f
                        Matrix.multiplyMM(panoramaMvp, 0, projectionMatrix, 0, panoramaView, 0)
                        drawVideo(eye, mesh.positions, mesh.texCoords, mesh.vertexCount, GLES20.GL_TRIANGLE_STRIP, panoramaMvp)
                    }
                }
            }

            setRectVertices(RectF(0f, 0f, UI_WIDTH.toFloat(), UI_HEIGHT.toFloat()))
            // Canvas bitmaps carry premultiplied alpha. Keep translucent controls legible while
            // letting the room or panorama show through the rest of the panel.
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            draw(
                program = uiProgram,
                target = GLES20.GL_TEXTURE_2D,
                texture = uiTexture,
                transform = mvp,
                texMatrix = uvIdentity,
                count = 4,
                vertices = positions,
                uvBuffer = texCoords,
                primitive = GLES20.GL_TRIANGLE_STRIP,
                keyUiBackground = frameBackgroundKeying && projection != VideoProjection.CINEMA,
                skipUiVideoRect = rect,
            )
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawCursor(aimX = view.latestAimX, aimY = view.latestAimY, progress = view.requestedCursor, viewProjection = mvp)
        }

        override fun onFinishFrame(viewport: Viewport?) = Unit

        override fun onRendererShutdown() = releaseGlResources()

        fun recenter() {
            framePose.requestRecenter()
        }

        fun releaseDetachedResources() {
            released = true
            releaseVideoOutput(notifyPlayer = true, deleteTexture = false)
        }

        fun releaseGlResources() {
            if (released) return
            released = true
            releaseVideoOutput(notifyPlayer = true, deleteTexture = true)
            if (uiTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(uiTexture), 0)
            if (uiProgram != 0) GLES20.glDeleteProgram(uiProgram)
            if (videoProgram != 0) GLES20.glDeleteProgram(videoProgram)
            if (colorProgram != 0) GLES20.glDeleteProgram(colorProgram)
            uiTexture = 0
            videoTexture = 0
            uiProgram = 0
            videoProgram = 0
            colorProgram = 0
        }

        private fun releaseVideoOutput(notifyPlayer: Boolean, deleteTexture: Boolean) {
            val oldSurface = surface
            val oldTexture = surfaceTexture
            surface = null
            surfaceTexture = null
            frameAvailable.set(false)
            hasVideoFrame = false
            oldTexture?.setOnFrameAvailableListener(null)
            if (deleteTexture && videoTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(videoTexture), 0)
            }
            videoTexture = 0
            if (notifyPlayer && oldSurface != null) {
                val detachAndRelease = {
                    try {
                        runCatching { onSurface(null) }
                            .onFailure { Log.w(TAG, "Surface callback failed", it) }
                    } finally {
                        oldSurface.release()
                        oldTexture?.release()
                    }
                }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    detachAndRelease()
                } else {
                    mainHandler.post { detachAndRelease() }
                }
            } else {
                oldSurface?.release()
                oldTexture?.release()
            }
        }

        private fun createVideoOutput() {
            if (videoProgram == 0) return
            videoTexture = makeTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            val texture = SurfaceTexture(videoTexture)
            texture.setDefaultBufferSize(VIDEO_BUFFER_WIDTH, VIDEO_BUFFER_HEIGHT)
            texture.setOnFrameAvailableListener { frameAvailable.set(true) }
            surfaceTexture = texture
            surface = Surface(texture)
            view.postSurface(surface)
        }

        private fun videoFrameUpdate() {
            if (!frameAvailable.getAndSet(false)) return
            val texture = surfaceTexture ?: return
            try {
                texture.updateTexImage()
                texture.getTransformMatrix(textureMatrix)
                hasVideoFrame = true
            } catch (error: RuntimeException) {
                Log.w(TAG, "Video texture update failed", error)
            }
        }

        private fun drawVideo(
            eye: CardboardView.Eye,
            vertexBuffer: FloatBuffer,
            uvBuffer: FloatBuffer,
            vertexCount: Int,
            primitive: Int,
            transform: FloatArray = mvp,
        ) {
            val rightEye = eye.eyeType == CardboardView.Eye.RIGHT
            Matrix.setIdentityM(eyeUvMatrix, 0)
            // Our meshes have V=0 at the top, whereas SurfaceTexture consumes lower-left GL
            // coordinates. Select the source eye in that space before applying decoder crops.
            eyeUvMatrix[5] = -1f
            eyeUvMatrix[13] = 1f
            when (frameVideoMode.stereoLayout) {
                VideoStereoLayout.MONO -> Unit
                VideoStereoLayout.SIDE_BY_SIDE -> {
                    eyeUvMatrix[0] = 0.5f
                    eyeUvMatrix[12] = if (rightEye) 0.5f else 0f
                }
                VideoStereoLayout.TOP_BOTTOM -> {
                    eyeUvMatrix[5] = -0.5f
                    eyeUvMatrix[13] = if (rightEye) 0.5f else 1f
                }
            }
            Matrix.multiplyMM(videoUvMatrix, 0, textureMatrix, 0, eyeUvMatrix, 0)
            draw(
                program = videoProgram,
                target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                texture = videoTexture,
                transform = transform,
                texMatrix = videoUvMatrix,
                count = vertexCount,
                vertices = vertexBuffer,
                uvBuffer = uvBuffer,
                primitive = primitive,
            )
        }

        private fun drawVirtualCinema() {
            drawSolid(roomWall.positions, roomWall.vertexCount, ROOM_WALL_COLOR)
            drawSolid(roomFloor.positions, roomFloor.vertexCount, ROOM_FLOOR_COLOR)
            drawSolid(roomCeiling.positions, roomCeiling.vertexCount, ROOM_CEILING_COLOR)
            for (light in roomLights) drawSolid(light.positions, light.vertexCount, ROOM_LIGHT_COLOR)
            drawSolid(roomSeats.positions, roomSeats.vertexCount, ROOM_SEAT_COLOR)
        }

        private fun drawSolid(vertexBuffer: FloatBuffer, vertexCount: Int, color: FloatArray) {
            GLES20.glUseProgram(colorProgram)
            val positionLocation = GLES20.glGetAttribLocation(colorProgram, "aPosition")
            val matrixLocation = GLES20.glGetUniformLocation(colorProgram, "uMvp")
            val colorLocation = GLES20.glGetUniformLocation(colorProgram, "uColor")
            GLES20.glUniformMatrix4fv(matrixLocation, 1, false, mvp, 0)
            GLES20.glUniform4fv(colorLocation, 1, color, 0)
            GLES20.glEnableVertexAttribArray(positionLocation)
            GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, 0, vertexBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
            GLES20.glDisableVertexAttribArray(positionLocation)
        }

        private fun uploadUiIfNeeded() {
            synchronized(view.uiLock) {
                if (!view.uiDirty && uiUploaded) return
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, uiTexture)
                if (uiUploaded) {
                    GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, view.frontBitmap)
                } else {
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, view.frontBitmap, 0)
                }
                frameBackgroundKeying = view.requestedBackgroundKeying
                view.uiDirty = false
                uiUploaded = true
            }
        }

        private fun makeTexture(target: Int): Int {
            val id = IntArray(1)
            GLES20.glGenTextures(1, id, 0)
            GLES20.glBindTexture(target, id[0])
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return id[0]
        }

        private fun setRectVertices(rect: RectF) {
            val left = (rect.left / UI_WIDTH - 0.5f) * SCREEN_WIDTH
            val right = (rect.right / UI_WIDTH - 0.5f) * SCREEN_WIDTH
            val top = (0.5f - rect.top / UI_HEIGHT) * SCREEN_HEIGHT
            val bottom = (0.5f - rect.bottom / UI_HEIGHT) * SCREEN_HEIGHT
            positions.clear()
            positions.put(floatArrayOf(left, bottom, -SCREEN_DISTANCE, right, bottom, -SCREEN_DISTANCE,
                left, top, -SCREEN_DISTANCE, right, top, -SCREEN_DISTANCE)).position(0)
            texCoords.clear()
            texCoords.put(BASE_UV).position(0)
        }

        private fun draw(
            program: Int,
            target: Int,
            texture: Int,
            transform: FloatArray,
            texMatrix: FloatArray,
            count: Int,
            vertices: FloatBuffer,
            uvBuffer: FloatBuffer,
            primitive: Int,
            keyUiBackground: Boolean = false,
            skipUiVideoRect: RectF? = null,
        ) {
            GLES20.glUseProgram(program)
            val positionLocation = GLES20.glGetAttribLocation(program, "aPosition")
            val uvLocation = GLES20.glGetAttribLocation(program, "aTexCoord")
            val matrixLocation = GLES20.glGetUniformLocation(program, "uMvp")
            val textureMatrixLocation = GLES20.glGetUniformLocation(program, "uTexMatrix")
            GLES20.glUniformMatrix4fv(matrixLocation, 1, false, transform, 0)
            GLES20.glUniformMatrix4fv(textureMatrixLocation, 1, false, texMatrix, 0)
            if (program == uiProgram) {
                GLES20.glUniform1f(
                    GLES20.glGetUniformLocation(program, "uKeyBackground"),
                    if (keyUiBackground) 1f else 0f,
                )
                val rect = skipUiVideoRect
                GLES20.glUniform1f(
                    GLES20.glGetUniformLocation(program, "uSkipVideoRect"),
                    if (rect != null) 1f else 0f,
                )
                val left = rect?.left?.div(UI_WIDTH)?.coerceIn(0f, 1f) ?: 0f
                val top = rect?.top?.div(UI_HEIGHT)?.coerceIn(0f, 1f) ?: 0f
                val right = rect?.right?.div(UI_WIDTH)?.coerceIn(0f, 1f) ?: 0f
                val bottom = rect?.bottom?.div(UI_HEIGHT)?.coerceIn(0f, 1f) ?: 0f
                GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uVideoRect"), left, top, right, bottom)
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(target, texture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0)
            GLES20.glEnableVertexAttribArray(positionLocation)
            GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, 0, vertices)
            GLES20.glEnableVertexAttribArray(uvLocation)
            GLES20.glVertexAttribPointer(uvLocation, 2, GLES20.GL_FLOAT, false, 0, uvBuffer)
            GLES20.glDrawArrays(primitive, 0, count)
            GLES20.glDisableVertexAttribArray(positionLocation)
            GLES20.glDisableVertexAttribArray(uvLocation)
        }

        private fun drawCursor(aimX: Float, aimY: Float, progress: Float, viewProjection: FloatArray) {
            if (progress < 0f || !aimX.isFinite() || !aimY.isFinite() ||
                aimX < -UI_WIDTH || aimX > UI_WIDTH * 2f || aimY < -UI_HEIGHT || aimY > UI_HEIGHT * 2f
            ) return
            val x = (aimX / UI_WIDTH - 0.5f) * SCREEN_WIDTH
            val y = (0.5f - aimY / UI_HEIGHT) * SCREEN_HEIGHT
            val z = -SCREEN_DISTANCE + 0.008f
            GLES20.glUseProgram(colorProgram)
            val positionLocation = GLES20.glGetAttribLocation(colorProgram, "aPosition")
            val matrixLocation = GLES20.glGetUniformLocation(colorProgram, "uMvp")
            val colorLocation = GLES20.glGetUniformLocation(colorProgram, "uColor")
            GLES20.glUniformMatrix4fv(matrixLocation, 1, false, viewProjection, 0)
            GLES20.glEnableVertexAttribArray(positionLocation)
            GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, 0, reticleVertices)
            if (progress == 0f) {
                val size = 0.009f
                reticleVertices.clear()
                reticleVertices.put(floatArrayOf(x - size, y, z, x + size, y, z, x, y - size, z, x, y + size, z)).position(0)
                GLES20.glUniform4f(colorLocation, 1f, 1f, 1f, 0.95f)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, 4)
            } else {
                val radius = 0.025f
                reticleVertices.clear()
                for (i in 0..RETICLE_SEGMENTS) {
                    val angle = (i.toFloat() / RETICLE_SEGMENTS) * (2f * PI.toFloat())
                    reticleVertices.put(x + cos(angle) * radius)
                    reticleVertices.put(y + sin(angle) * radius)
                    reticleVertices.put(z)
                }
                reticleVertices.position(0)
                GLES20.glUniform4f(colorLocation, 0.75f, 0.77f, 0.82f, 0.72f)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, RETICLE_SEGMENTS + 1)
                val progressCount = (RETICLE_SEGMENTS * progress).toInt().coerceAtLeast(1)
                reticleVertices.position(0)
                GLES20.glUniform4f(colorLocation, 1f, 0.32f, 0.55f, 1f)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, progressCount + 1)
            }
            GLES20.glDisableVertexAttribArray(positionLocation)
        }

    }

    companion object {
        private const val TAG = "VrBiliTheater"
        const val UI_WIDTH = 1440
        const val UI_HEIGHT = 900
        private const val SCREEN_WIDTH = 2.56f
        private const val SCREEN_HEIGHT = 1.6f
        private const val SCREEN_DISTANCE = 2.4f
        private const val ROOM_RADIUS = 14f
        private const val ROOM_FLOOR_Y = -2.4f
        private const val ROOM_CEILING_Y = 5.2f
        private const val VIDEO_BUFFER_WIDTH = 1440
        private const val VIDEO_BUFFER_HEIGHT = 900
        private const val NEAR = 0.05f
        private const val FAR = 50f
        private const val RETICLE_SEGMENTS = 48
        private val FORWARD = floatArrayOf(0f, 0f, -1f, 0f)
        private val BASE_UV = floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)
        private val ROOM_WALL_COLOR = floatArrayOf(0.065f, 0.074f, 0.105f, 1f)
        private val ROOM_FLOOR_COLOR = floatArrayOf(0.028f, 0.032f, 0.045f, 1f)
        private val ROOM_CEILING_COLOR = floatArrayOf(0.012f, 0.015f, 0.022f, 1f)
        private val ROOM_LIGHT_COLOR = floatArrayOf(0.34f, 0.12f, 0.11f, 0.9f)
        private val ROOM_SEAT_COLOR = floatArrayOf(0.028f, 0.031f, 0.043f, 1f)

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uMvp;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
              gl_Position = uMvp * aPosition;
              vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """
        private const val TEXTURE_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            uniform float uKeyBackground;
            uniform float uSkipVideoRect;
            uniform vec4 uVideoRect;
            varying vec2 vTexCoord;
            void main() {
              vec4 color = texture2D(uTexture, vTexCoord);
              // Knock out the black video placeholder while preserving captions and overlays.
              if (uSkipVideoRect > 0.5 &&
                  vTexCoord.x >= uVideoRect.x && vTexCoord.x <= uVideoRect.z &&
                  vTexCoord.y >= uVideoRect.y && vTexCoord.y <= uVideoRect.w) {
                color *= smoothstep(0.024, 0.045, max(max(color.r, color.g), color.b));
              }
              if (uKeyBackground > 0.5) {
                float distanceToNavy = distance(color.rgb, vec3(17.0, 21.0, 34.0) / 255.0);
                float keep = smoothstep(0.012, 0.027, distanceToNavy);
                // The player also paints a pure-black background behind its toolbar.
                keep *= mix(0.48, 1.0, smoothstep(0.0, 0.02, length(color.rgb)));
                color *= keep;
              }
              gl_FragColor = color;
            }
        """
        private const val OES_SHADER = """#extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            varying vec2 vTexCoord;
            void main() { gl_FragColor = texture2D(uTexture, vTexCoord); }
        """
        private const val COLOR_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() { gl_FragColor = uColor; }
        """

        private fun floatBuffer(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        private data class Mesh(
            val positions: FloatBuffer,
            val texCoords: FloatBuffer,
            val vertexCount: Int,
        )

        private fun buildPanoramaMesh(horizontalCoverageDegrees: Float): Mesh {
            val columns = if (horizontalCoverageDegrees >= 360f) 180 else 96
            val rows = 72
            val vertexCount = rows * (2 * (columns + 1) + 2) - 2
            val positions = floatBuffer(vertexCount * 3)
            val texCoords = floatBuffer(vertexCount * 2)
            val halfCoverage = horizontalCoverageDegrees * PI.toFloat() / 360f
            val radius = 30f

            fun append(longitudeFraction: Float, latitudeFraction: Float) {
                val longitude = -halfCoverage + 2f * halfCoverage * longitudeFraction
                val latitude = PI.toFloat() * (0.5f - latitudeFraction)
                val cosLatitude = cos(latitude)
                positions.put(sin(longitude) * cosLatitude * radius)
                positions.put(sin(latitude) * radius)
                positions.put(-cos(longitude) * cosLatitude * radius)
                texCoords.put(longitudeFraction)
                texCoords.put(latitudeFraction)
            }

            for (row in 0 until rows) {
                val v0 = row.toFloat() / rows
                val v1 = (row + 1).toFloat() / rows
                // Duplicate strip endpoints to join rows with zero-area triangles.
                if (row > 0) append(0f, v0)
                for (column in 0..columns) {
                    val u = column.toFloat() / columns
                    append(u, v0)
                    append(u, v1)
                }
                if (row + 1 < rows) append(1f, v1)
            }
            positions.position(0)
            texCoords.position(0)
            return Mesh(positions, texCoords, vertexCount)
        }

        private fun buildRoomWall(): Mesh {
            val segments = 192
            val vertexCount = segments * 6
            val positions = floatBuffer(vertexCount * 3)
            val texCoords = floatBuffer(vertexCount * 2)
            val start = -PI.toFloat()
            val end = PI.toFloat()

            fun append(angle: Float, y: Float) {
                positions.put(sin(angle) * ROOM_RADIUS)
                positions.put(y)
                positions.put(-cos(angle) * ROOM_RADIUS)
                texCoords.put((angle - start) / (end - start))
                texCoords.put((y - ROOM_FLOOR_Y) / (ROOM_CEILING_Y - ROOM_FLOOR_Y))
            }
            for (i in 0 until segments) {
                val a0 = start + (end - start) * i / segments
                val a1 = start + (end - start) * (i + 1) / segments
                append(a0, ROOM_FLOOR_Y); append(a1, ROOM_FLOOR_Y); append(a0, ROOM_CEILING_Y)
                append(a1, ROOM_FLOOR_Y); append(a1, ROOM_CEILING_Y); append(a0, ROOM_CEILING_Y)
            }
            positions.position(0); texCoords.position(0)
            return Mesh(positions, texCoords, vertexCount)
        }

        private fun buildRoomCap(y: Float): Mesh {
            val segments = 192
            val positions = floatBuffer(segments * 3 * 3)
            val texCoords = floatBuffer(segments * 3 * 2)
            val start = -PI.toFloat()
            val end = PI.toFloat()
            val centerRadius = 0f
            val outerRadius = 16f
            for (i in 0 until segments) {
                val a0 = start + (end - start) * i / segments
                val a1 = start + (end - start) * (i + 1) / segments
                fun append(angle: Float, radius: Float) {
                    positions.put(sin(angle) * radius)
                    positions.put(y)
                    positions.put(-cos(angle) * radius)
                    texCoords.put((sin(angle) * radius / outerRadius + 1f) * 0.5f)
                    texCoords.put((cos(angle) * radius / outerRadius + 1f) * 0.5f)
                }
                append(a0, centerRadius); append(a1, outerRadius); append(a0, outerRadius)
            }
            positions.position(0); texCoords.position(0)
            return Mesh(positions, texCoords, segments * 3)
        }

        private fun buildWallRibbon(angleStart: Float, angleEnd: Float): Mesh {
            val positions = floatBuffer(6 * 3)
            val texCoords = floatBuffer(6 * 2)
            val bottomY = ROOM_FLOOR_Y + 0.7f
            val topY = ROOM_CEILING_Y - 1.1f
            fun append(angle: Float, y: Float) {
                positions.put(sin(angle) * (ROOM_RADIUS - 0.06f))
                positions.put(y)
                positions.put(-cos(angle) * (ROOM_RADIUS - 0.06f))
                texCoords.put((angle - angleStart) / (angleEnd - angleStart))
                texCoords.put((y - bottomY) / (topY - bottomY))
            }
            append(angleStart, bottomY); append(angleEnd, bottomY); append(angleStart, topY)
            append(angleEnd, bottomY); append(angleEnd, topY); append(angleStart, topY)
            positions.position(0); texCoords.position(0)
            return Mesh(positions, texCoords, 6)
        }

        private fun buildCinemaSeats(): Mesh {
            val seatCenters = mutableListOf<FloatArray>()
            for (row in 0 until 5) {
                val z = -2.8f - row * 1.05f
                for (column in -5..5) {
                    if (column == 0 && row < 3) continue
                    seatCenters += floatArrayOf(column * 0.92f, ROOM_FLOOR_Y + 0.22f + row * 0.035f, z)
                }
            }
            // 12 triangles per seat for the cushion, backrest, and two armrests.
            val vertexCount = seatCenters.size * 36
            val positions = floatBuffer(vertexCount * 3)
            val texCoords = floatBuffer(vertexCount * 2)
            fun triangle(a: FloatArray, b: FloatArray, c: FloatArray) {
                for (point in arrayOf(a, b, c)) {
                    positions.put(point[0]); positions.put(point[1]); positions.put(point[2])
                    texCoords.put(0f); texCoords.put(0f)
                }
            }
            fun quad(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray) {
                triangle(a, b, c); triangle(a, c, d)
            }
            for ((x, baseY, z) in seatCenters) {
                val halfWidth = 0.31f
                val cushionY = baseY + 0.24f
                val backTop = baseY + 1.04f
                val frontZ = z + 0.32f
                val backZ = z - 0.24f
                // Cushion top, backrest front, side arms and outer silhouette.
                quad(floatArrayOf(x - halfWidth, cushionY, frontZ), floatArrayOf(x + halfWidth, cushionY, frontZ),
                    floatArrayOf(x + halfWidth, cushionY, backZ), floatArrayOf(x - halfWidth, cushionY, backZ))
                quad(floatArrayOf(x - halfWidth, cushionY, backZ), floatArrayOf(x + halfWidth, cushionY, backZ),
                    floatArrayOf(x + halfWidth, backTop, backZ), floatArrayOf(x - halfWidth, backTop, backZ))
                for (side in listOf(-1f, 1f)) {
                    val armX = x + side * halfWidth
                    val armOuter = armX + side * 0.12f
                    quad(floatArrayOf(armX, cushionY, frontZ), floatArrayOf(armOuter, cushionY, frontZ),
                        floatArrayOf(armOuter, baseY + 0.59f, backZ), floatArrayOf(armX, baseY + 0.59f, backZ))
                    quad(floatArrayOf(armOuter, baseY + 0.59f, backZ), floatArrayOf(armOuter, baseY + 0.59f, frontZ),
                        floatArrayOf(armOuter, cushionY, frontZ), floatArrayOf(armOuter, cushionY, backZ))
                }
            }
            positions.position(0); texCoords.position(0)
            return Mesh(positions, texCoords, vertexCount)
        }
    }
}
