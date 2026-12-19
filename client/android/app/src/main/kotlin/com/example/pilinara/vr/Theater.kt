/* Portions adapted from OpenNOW-VR r11. Copyright (c) 2025 Zortos. Licensed under MIT. See OPENNOW_LICENSE.txt. Source commit: 608d3803218e2a7dba6f6d691ea498e889d6381e. */
package com.example.pilinara.vr

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
 * UI and video are independent textures. Each UI crop occupies its own world-space window.
 * Video can occupy the main window, hemisphere or full sphere.
 *
 * The copied UI frames are double-buffered. [submit] returns only after the input bitmap has
 * been copied, and the GL thread holds the same lock while uploading a frame.
 */
class Theater(
    private val activity: Activity,
    private val onSurface: (Surface?) -> Unit,
    private val onAim: (Float, Float) -> Unit,
    private val enableExternalVideo: Boolean = false,
    private val onSurfaceRetiring: ((Surface, () -> Unit) -> Unit)? = null,
    private val onVideoFrame: () -> Unit = {},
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
    private data class VideoDimensions(val width: Int, val height: Int)
    @Volatile private var requestedVideoDimensions = VideoDimensions(VIDEO_BUFFER_WIDTH, VIDEO_BUFFER_HEIGHT)
    @Volatile private var requestedEnvironment = TheaterEnvironment.VIRTUAL_CINEMA
    private data class PanelScene(val panels: List<SpatialPanel>, val cinema: Boolean)
    @Volatile private var requestedScene = PanelScene(emptyList(), false)
    private var requestedBackgroundKeying = false // Protected by uiLock along with frontBitmap.
    @Volatile private var started = false
    @Volatile private var disposed = false
    private val aimPending = AtomicBoolean(false)
    private val notifyNextVideoFrame = AtomicBoolean(true)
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
        // Flutter uses a normal SurfaceView. Keep the Cardboard eyes above that surface while
        // PixelCopy continues to sample FlutterSurfaceView directly underneath.
        setZOrderMediaOverlay(true)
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

    /** Release Cardboard resources after the video owner detaches its native output. */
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

    /** Resize on the GL owner before mpv is allowed to bind the output Surface. */
    fun sizeVideoOutput(width: Int, height: Int, complete: (Boolean) -> Unit) {
        if (disposed || width <= 0 || height <= 0) {
            complete(false)
            return
        }
        queueEvent {
            val sized = runCatching { glRenderer.sizeVideoOutput(width, height) }
                .onFailure { Log.w(TAG, "Video output resize failed", it) }
                .getOrDefault(false)
            if (sized) requestedVideoDimensions = VideoDimensions(width, height)
            mainHandler.post { complete(sized && !disposed) }
        }
    }

    /** A fresh wrapper for each media load avoids reconnecting the same producer endpoint. */
    fun createVideoSurface(complete: (Surface?) -> Unit) {
        if (disposed) {
            complete(null)
            return
        }
        queueEvent {
            val output = runCatching { glRenderer.createVideoSurface() }
                .onFailure { Log.w(TAG, "Video Surface creation failed", it) }
                .getOrNull()
            mainHandler.post {
                if (disposed) {
                    output?.release()
                    complete(null)
                } else {
                    complete(output)
                }
            }
        }
    }

    fun requestVideoFrameNotification() {
        notifyNextVideoFrame.set(true)
    }

    /** Each UI crop becomes a separate world-space window, including its gaze hit surface. */
    fun panels(rects: Map<String, RectF>, cinema: Boolean) {
        requestedScene = PanelScene(SpatialPanel.layout(rects.mapValues { (_, r) ->
            PanelSource(r.left, r.top, r.right, r.bottom)
        }, cinema), cinema)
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
        private var backdropProgram = 0
        private var backdropTexture = 0
        private var hasBackdropImage = false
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
        private val aimThrottle = AtomicBoolean(false)
        private val framePose = VrFramePose()
        private var frameVideoMode = RenderVideoMode()
        private var frameEnvironment = TheaterEnvironment.VIRTUAL_CINEMA
        private var frameVideoRect: RectF? = null
        private var frameBackgroundKeying = false
        private var framePanels = emptyList<SpatialPanel>()
        private var frameCinema = false
        private var frameHit: PanelHit? = null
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
            backdropProgram = VrGlProgram.createProgram(VERTEX_SHADER, BACKDROP_SHADER)
            backdropTexture = makeTexture(GLES20.GL_TEXTURE_2D)
            val image = runCatching {
                host.assets.open("scenes/cinema.webp").use { BitmapFactory.decodeStream(it) }
            }.onFailure { Log.w(TAG, "Cinema backdrop not available", it) }.getOrNull()
            hasBackdropImage = image != null
            val upload = image ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, upload, 0)
            upload.recycle()
            videoProgram = if (enableExternalVideo) {
                runCatching { VrGlProgram.createProgram(VERTEX_SHADER, OES_SHADER) }
                    .onFailure { Log.e(TAG, "External texture shader unavailable", it) }
                    .getOrDefault(0)
            } else {
                0
            }
            uiTexture = makeTexture(GLES20.GL_TEXTURE_2D)
            uiUploaded = false
            if (enableExternalVideo) createVideoOutput()
        }

        override fun onSurfaceChanged(width: Int, height: Int) = Unit

        override fun onNewFrame(headTransform: HeadTransform) {
            // Keep source format identical in both eyes even if UI settings change mid-frame.
            frameVideoMode = view.requestedVideoMode
            frameEnvironment = view.requestedEnvironment
            frameVideoRect = view.requestedVideoRect?.let { sourceRect ->
                if (frameVideoMode.projection == VideoProjection.CINEMA) {
                    fitVideoRect(sourceRect, view.requestedVideoDimensions, frameVideoMode.stereoLayout)
                } else sourceRect
            }
            val scene = view.requestedScene
            framePanels = scene.panels
            frameCinema = scene.cinema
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
            val aimX: Float
            val aimY: Float
            frameHit = SpatialPanel.nearest(framePanels, ray[0], ray[1], ray[2])
            val hit = frameHit
            if (framePanels.isNotEmpty()) {
                aimX = hit?.pixelX ?: -UI_WIDTH.toFloat()
                aimY = hit?.pixelY ?: -UI_HEIGHT.toFloat()
            } else if (ray[2] < -0.03f) {
                val distance = SCREEN_DISTANCE / -ray[2]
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

            drawBackdrop(eye, projectionMatrix)

            val projection = frameVideoMode.projection
            val rect = frameVideoRect
            val visibleVideoRect = rect?.takeIf { hasVideoFrame && videoProgram != 0 }
            if (visibleVideoRect != null) {
                when (projection) {
                    VideoProjection.CINEMA -> {
                        setRectVertices(visibleVideoRect, framePanels.firstOrNull {
                            it.source.contains(visibleVideoRect.centerX(), visibleVideoRect.centerY())
                        })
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

            // Canvas bitmaps carry premultiplied alpha. Keep translucent controls legible while
            // letting the room or panorama show through the rest of the panel.
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            val panels = framePanels
            if (panels.isEmpty()) {
                setRectVertices(RectF(0f, 0f, UI_WIDTH.toFloat(), UI_HEIGHT.toFloat()))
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
                skipUiVideoRect = visibleVideoRect,
                )
            } else for (panel in panels) {
                val source = panel.source
                setRectVertices(RectF(source.left, source.top, source.right, source.bottom), panel, cropUv = true)
                draw(uiProgram, GLES20.GL_TEXTURE_2D, uiTexture, mvp, uvIdentity, 4,
                    positions, texCoords, GLES20.GL_TRIANGLE_STRIP,
                    keyUiBackground = false, skipUiVideoRect = visibleVideoRect,
                    windowRect = RectF(source.left, source.top, source.right, source.bottom))
            }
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
            if (backdropProgram != 0) GLES20.glDeleteProgram(backdropProgram)
            if (backdropTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(backdropTexture), 0)
            uiTexture = 0
            videoTexture = 0
            uiProgram = 0
            videoProgram = 0
            colorProgram = 0
            backdropProgram = 0
            backdropTexture = 0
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
                    val release: () -> Unit = {
                        oldSurface.release()
                        oldTexture?.release()
                    }
                    if (onSurfaceRetiring != null) {
                        onSurfaceRetiring.invoke(oldSurface, release)
                    } else {
                        runCatching { onSurface(null) }
                            .onFailure { Log.w(TAG, "Surface callback failed", it) }
                        release()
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

        fun sizeVideoOutput(width: Int, height: Int): Boolean {
            val texture = surfaceTexture ?: return false
            if (released) return false
            texture.setDefaultBufferSize(width, height)
            return true
        }

        fun createVideoSurface(): Surface? {
            val texture = surfaceTexture?.takeUnless { released } ?: return null
            // Do not display the previous media's last frame after a new producer binds.
            frameAvailable.set(false)
            hasVideoFrame = false
            return Surface(texture)
        }

        private fun fitVideoRect(rect: RectF, dimensions: VideoDimensions, stereo: VideoStereoLayout): RectF {
            var width = dimensions.width.toFloat()
            var height = dimensions.height.toFloat()
            if (stereo == VideoStereoLayout.SIDE_BY_SIDE) width *= .5f
            if (stereo == VideoStereoLayout.TOP_BOTTOM) height *= .5f
            if (width <= 0f || height <= 0f) return rect
            val scale = minOf(rect.width() / width, rect.height() / height)
            val halfWidth = width * scale / 2f
            val halfHeight = height * scale / 2f
            return RectF(rect.centerX() - halfWidth, rect.centerY() - halfHeight,
                rect.centerX() + halfWidth, rect.centerY() + halfHeight)
        }

        private fun videoFrameUpdate() {
            if (!frameAvailable.getAndSet(false)) return
            val texture = surfaceTexture ?: return
            try {
                texture.updateTexImage()
                texture.getTransformMatrix(textureMatrix)
                hasVideoFrame = true
                // This also acknowledges a new player bound to an existing EGL context.
                if (notifyNextVideoFrame.getAndSet(false)) {
                    mainHandler.post { if (!disposed) onVideoFrame() }
                }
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

        private fun drawBackdrop(eye: CardboardView.Eye, projection: FloatArray) {
            eye.eyeView.copyInto(panoramaView)
            panoramaView[12] = 0f
            panoramaView[13] = 0f
            panoramaView[14] = 0f
            Matrix.multiplyMM(panoramaMvp, 0, projection, 0, panoramaView, 0)
            GLES20.glUseProgram(backdropProgram)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(backdropProgram, "uHasImage"),
                if (frameCinema && hasBackdropImage && frameVideoMode.projection == VideoProjection.CINEMA &&
                    frameEnvironment == TheaterEnvironment.VIRTUAL_CINEMA) 1f else 0f)
            val mesh = panorama360
            draw(backdropProgram, GLES20.GL_TEXTURE_2D, backdropTexture, panoramaMvp, uvIdentity,
                mesh.vertexCount, mesh.positions, mesh.texCoords, GLES20.GL_TRIANGLE_STRIP)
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

        private fun setRectVertices(rect: RectF, panel: SpatialPanel? = null, cropUv: Boolean = false) {
            if (panel != null) {
                positions.clear()
                for ((x, y) in arrayOf(rect.left to rect.bottom, rect.right to rect.bottom,
                    rect.left to rect.top, rect.right to rect.top)) positions.put(panel.point(x, y))
                positions.position(0)
                texCoords.clear()
                if (cropUv) texCoords.put(floatArrayOf(rect.left / UI_WIDTH, rect.bottom / UI_HEIGHT,
                    rect.right / UI_WIDTH, rect.bottom / UI_HEIGHT, rect.left / UI_WIDTH, rect.top / UI_HEIGHT,
                    rect.right / UI_WIDTH, rect.top / UI_HEIGHT)) else texCoords.put(BASE_UV)
                texCoords.position(0)
                return
            }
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
            windowRect: RectF? = null,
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
                GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uClipWindow"), if (windowRect != null) 1f else 0f)
                GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uWindowRect"),
                    (windowRect?.left ?: 0f) / UI_WIDTH, (windowRect?.top ?: 0f) / UI_HEIGHT,
                    (windowRect?.right ?: 0f) / UI_WIDTH, (windowRect?.bottom ?: 0f) / UI_HEIGHT)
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
            val hit = frameHit
            if (framePanels.isNotEmpty() && hit == null) return
            val center = hit?.panel?.point(hit.pixelX, hit.pixelY, .012f) ?: floatArrayOf(
                (aimX / UI_WIDTH - .5f) * SCREEN_WIDTH,
                (.5f - aimY / UI_HEIGHT) * SCREEN_HEIGHT, -SCREEN_DISTANCE + .008f)
            val axisX = hit?.panel?.axisX ?: 1f
            val axisZ = hit?.panel?.axisZ ?: 0f
            fun append(localX: Float, localY: Float) {
                reticleVertices.put(center[0] + localX * axisX)
                reticleVertices.put(center[1] + localY)
                reticleVertices.put(center[2] + localX * axisZ)
            }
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
                append(-size, 0f); append(size, 0f); append(0f, -size); append(0f, size)
                reticleVertices.position(0)
                GLES20.glUniform4f(colorLocation, 1f, 1f, 1f, 0.95f)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, 4)
            } else {
                val radius = 0.025f
                reticleVertices.clear()
                for (i in 0..RETICLE_SEGMENTS) {
                    val angle = (i.toFloat() / RETICLE_SEGMENTS) * (2f * PI.toFloat())
                    append(cos(angle) * radius, sin(angle) * radius)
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
        private const val VIDEO_BUFFER_WIDTH = 1440
        private const val VIDEO_BUFFER_HEIGHT = 900
        private const val NEAR = 0.05f
        private const val FAR = 50f
        private const val RETICLE_SEGMENTS = 48
        private val FORWARD = floatArrayOf(0f, 0f, -1f, 0f)
        private val BASE_UV = floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)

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
            uniform float uClipWindow;
            uniform vec4 uWindowRect;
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
              if (uClipWindow > 0.5) {
                vec2 pixels = vec2(1440.0, 900.0);
                vec2 halfSize = (uWindowRect.zw - uWindowRect.xy) * pixels * 0.5;
                vec2 center = (uWindowRect.xy + uWindowRect.zw) * pixels * 0.5;
                float radius = min(22.0, min(halfSize.x, halfSize.y));
                vec2 q = abs(vTexCoord * pixels - center) - halfSize + radius;
                float distanceToEdge = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
                color *= 1.0 - smoothstep(-1.0, 1.0, distanceToEdge);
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

        private const val BACKDROP_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            uniform float uHasImage;
            varying vec2 vTexCoord;
            void main() {
              float hy = (vTexCoord.y - 0.54) * 6.0;
              float gx = (vTexCoord.x - 0.5) * 5.0;
              float horizon = exp(-hy * hy);
              float glow = exp(-gx * gx);
              vec3 space = mix(vec3(0.016, 0.023, 0.047), vec3(0.038, 0.074, 0.12), horizon);
              space += vec3(0.014, 0.022, 0.034) * horizon * glow;
              vec3 room = texture2D(uTexture, vTexCoord).rgb * 0.48;
              gl_FragColor = vec4(mix(space, room, uHasImage), 1.0);
            }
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

    }
}
