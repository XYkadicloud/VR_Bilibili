package com.example.pilinara.vr

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.flutter.plugin.common.MethodChannel
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Android-side lifecycle and frame capture host for PiliBabel's spatial Flutter atlas.
 *
 * The capture source must be the FlutterSurfaceView itself. Never pass this host's Cardboard
 * surface or use PixelCopy(window), since either can capture the compositor recursively.
 * Flutter's current Android embedding renders its app tree into a SurfaceView. If that changes
 * to TextureView or a different composition path, frame capture must be reworked and verified.
 *
 * The compositor presents the captured Flutter atlas as independent Cardboard planes.
 * CardboardVideoOutput separately leases an OES Surface to the media-kit video controller.
 */
internal class CardboardVrHost(
    private val activity: Activity,
    private val root: FrameLayout,
    private val flutterSurface: SurfaceView,
    private val flutterView: View,
    private val channel: MethodChannel,
    videoChannel: MethodChannel,
    private val onInputOwnershipChanged: () -> Unit = {},
) {
    val isInVrSession: Boolean
        get() = theater != null

    private val handler = Handler(Looper.getMainLooper())
    private var theater: Theater? = null
    private var active = false
    private var copying = false
    private var dirty = true
    private var lastCaptureAt = 0L
    private var frame: Bitmap? = null
    private var frameBitmapInCopy: Bitmap? = null
    private var originalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var originalSystemUiVisibility = 0
    private var cinema = false
    private var panelRects: Map<String, RectF> = emptyMap()
    private var latestAimX = -1f
    private var latestAimY = -1f
    private var dwellTarget: String? = null
    private var dwellStartedAt = 0L
    private var dwellOriginX = Float.NaN
    private var dwellOriginY = Float.NaN
    private var dwellBlockedUntil = 0L
    private var dwellLatched = false
    private var requireGazeExit = true
    private var lastProgress = 0f
    private var gazeDwellEnabled = false
    private var modalActive = false
    private var modalDwellEnabled = true
    private var mainPanelIsVideo = false
    private var videoProjection = VideoProjection.CINEMA
    private var videoStereoLayout = VideoStereoLayout.MONO
    private var latestSessionEpoch = -1L
    private var dwellDurationMs = DEFAULT_DWELL_DURATION_MS
    private var controllerMapping: Map<String, Int> = DEFAULT_CONTROLLER_MAPPING
    private val videoOutput = CardboardVideoOutput(
        channel = videoChannel,
        theater = { theater },
        isEnabled = { theater != null && mainPanelIsVideo && active },
        configureFormat = { projection, stereo ->
            videoProjection = projection
            videoStereoLayout = stereo
            configureRenderer()
            blockGaze()
        },
    )

    private val drawObserver = object : android.view.ViewTreeObserver.OnDrawListener {
        override fun onDraw() {
            dirty = true
        }
    }
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        dirty = true
    }

    init {
        require(flutterSurface !is com.google.cardboard.sdk.CardboardView) {
            "PixelCopy source must be FlutterSurfaceView, not CardboardView"
        }
        require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            "Cardboard PixelCopy requires Android 7.0/API 24 or later"
        }
    }

    /** Install the `PiliNara/CardboardVR` method channel handlers. */
    fun installChannelHandler() {
        videoOutput.install()
        channel.setMethodCallHandler { call, result ->
            try {
                when (call.method) {
                    "enter" -> result.success(enter())
                    "exit" -> {
                        exit()
                        result.success(true)
                    }
                    "recenter" -> {
                        recenter()
                        result.success(true)
                    }
                    "blockGaze" -> {
                        blockGaze()
                        result.success(true)
                    }
                    "configureInteraction" -> {
                        val args = call.arguments as? Map<*, *>
                        gazeDwellEnabled = args?.get("gazeDwellEnabled") as? Boolean ?: false
                        modalActive = args?.get("modalActive") as? Boolean ?: false
                        modalDwellEnabled = args?.get("modalDwellEnabled") as? Boolean ?: true
                        mainPanelIsVideo = args?.get("mainPanelIsVideo") as? Boolean ?: false
                        dwellDurationMs = (args?.get("dwellDurationMs") as? Number)?.toLong()
                            ?.coerceIn(MIN_DWELL_DURATION_MS, MAX_DWELL_DURATION_MS)
                            ?: DEFAULT_DWELL_DURATION_MS
                        blockGaze()
                        configureRenderer()
                        videoOutput.notifyStateChanged()
                        result.success(true)
                    }
                    "configureControllerMapping" -> {
                        val args = call.arguments as? Map<*, *>
                        configureControllerMapping(args?.get("mapping"))
                        result.success(true)
                    }
                    "configurePanels" -> {
                        val args = call.arguments as? Map<*, *>
                        val epoch = (args?.get("sessionEpoch") as? Number)?.toLong() ?: 0L
                        if (epoch < latestSessionEpoch) {
                            result.success(false)
                            return@setMethodCallHandler
                        }
                        latestSessionEpoch = epoch
                        configurePanels(
                            parsePanelRects(args?.get("panels")),
                            args?.get("cinema") as? Boolean ?: false,
                        )
                        result.success(true)
                    }
                    "pause" -> {
                        pause()
                        result.success(true)
                    }
                    "resume" -> {
                        resume()
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "Cardboard method ${call.method} failed", error)
                result.error("cardboard_vr", error.message ?: "Cardboard action failed", null)
            }
        }
    }

    /** Enter Cardboard mode. A false result means the Cardboard view could not be created. */
    fun enter(): Boolean {
        if (theater != null) return true
        return try {
            originalOrientation = activity.requestedOrientation
            originalSystemUiVisibility = activity.window.decorView.systemUiVisibility
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }

            lateinit var created: Theater
            created = Theater(
                activity = activity,
                onSurface = { surface ->
                    if (theater === created) videoOutput.surfaceAvailable(surface)
                },
                onAim = ::onAim,
                enableExternalVideo = true,
                onSurfaceRetiring = videoOutput::surfaceRetiring,
                onVideoFrame = {
                    if (theater === created) videoOutput.firstVideoFrame()
                },
            )
            theater = created
            root.addView(
                created,
                0,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            root.addOnLayoutChangeListener(layoutListener)
            flutterSurface.addOnLayoutChangeListener(layoutListener)
            flutterSurface.viewTreeObserver.addOnDrawListener(drawObserver)
            created.setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                    activateAim()
                }
                true
            }
            blockGaze()
            configureRenderer()
            dirty = true
            resume()
            true
        } catch (error: Throwable) {
            Log.e(TAG, "Unable to enter Cardboard mode", error)
            exit()
            restoreActivityChrome()
            false
        }
    }

    /** Leave Cardboard and restore the Activity's pre-VR orientation and system bars. */
    fun exit() {
        val view = theater ?: return
        theater = null
        videoOutput.surfaceAvailable(null)
        active = false
        handler.removeCallbacks(captureTick)
        root.removeOnLayoutChangeListener(layoutListener)
        flutterSurface.removeOnLayoutChangeListener(layoutListener)
        if (flutterSurface.viewTreeObserver.isAlive) {
            flutterSurface.viewTreeObserver.removeOnDrawListener(drawObserver)
        }
        runCatching { view.dispose() }
        root.removeView(view)
        val oldFrame = frame
        frame = null
        if (oldFrame !== frameBitmapInCopy) oldFrame?.recycle()
        panelRects = emptyMap()
        cinema = false
        modalActive = false
        modalDwellEnabled = true
        mainPanelIsVideo = false
        videoProjection = VideoProjection.CINEMA
        videoStereoLayout = VideoStereoLayout.MONO
        latestSessionEpoch = -1L
        latestAimX = -1f
        latestAimY = -1f
        restoreActivityChrome()
        blockGaze()
    }

    /** Activity destruction permanently closes the output after Surface retirement. */
    fun dispose() {
        exit()
        videoOutput.dispose()
    }

    /** Call from Activity.onPause(). */
    fun pause() {
        active = false
        videoOutput.notifyStateChanged()
        handler.removeCallbacks(captureTick)
        theater?.pause()
        blockGaze()
    }

    /** Call from Activity.onResume() or the matching method-channel command. */
    fun resume() {
        val view = theater ?: return
        if (active) return
        active = true
        blockGaze()
        view.start()
        videoOutput.notifyStateChanged(force = true)
        handler.removeCallbacks(captureTick)
        handler.post(captureTick)
    }

    /** Recenter head pose and require a fresh gaze after the pose changes. */
    fun recenter() {
        blockGaze()
        theater?.recenter()
    }

    /**
     * Replace the visible atlas crops. The map keys are `main`, `details`, `comments`,
     * `controls`, and `dock`. Rectangles are in the fixed 1440x900 atlas coordinate space.
     * Any layout/mode change cancels pending dwell activation.
     */
    fun configurePanels(rects: Map<String, RectF>, cinemaMode: Boolean) {
        val sanitized = rects.mapNotNull { (id, rect) ->
            val nativeId = when (id) {
                "details" -> "left"
                "comments" -> "right"
                else -> id
            }
            val valid = rect.left.isFinite() && rect.top.isFinite() &&
                rect.right.isFinite() && rect.bottom.isFinite() &&
                rect.width() > 1f && rect.height() > 1f
            if (valid && nativeId in PANEL_IDS) nativeId to RectF(rect) else null
        }.toMap()
        val changed = cinema != cinemaMode || !sameRects(panelRects, sanitized)
        panelRects = sanitized
        cinema = cinemaMode
        configureRenderer()
        if (changed) blockGaze()
        dirty = true
    }

    /** Return the configured action for a key code, if the user mapped one. */
    fun controllerActionFor(keyCode: Int): String? =
        controllerMapping.entries.firstOrNull { it.value == keyCode }?.key

    private fun configureControllerMapping(raw: Any?) {
        val values = raw as? Map<*, *>
            ?: throw IllegalArgumentException("Controller mapping is missing")
        val parsed = values.mapNotNull { (key, value) ->
            if (key !is String || value !is Number) return@mapNotNull null
            key to value.toInt()
        }.toMap()
        require(parsed.keys == DEFAULT_CONTROLLER_MAPPING.keys) {
            "Controller mapping must contain every supported action"
        }
        require(parsed.values.toSet().size == parsed.size) {
            "A controller key cannot be assigned to more than one action"
        }
        require(parsed.values.all(ALLOWED_CONTROLLER_KEYS::contains)) {
            "A reserved or unsupported key is assigned to an action"
        }
        controllerMapping = parsed.toMap()
        blockGaze()
    }

    /** Called by the Activity for a controller confirm key. A/B input is a deliberate click. */
    fun activateAim(): Boolean {
        if (theater == null || latestAimX < 0f || latestAimY < 0f) return false
        val accepted = publishGazeClick(latestAimX, latestAimY)
        blockGaze()
        return accepted
    }

    /**
     * Clear a pending dwell after a route, tab, mode, or player operation changes ownership.
     * The next gaze must leave all windows and re-enter before it can activate.
     */
    fun blockGaze() {
        dwellTarget = null
        dwellStartedAt = 0L
        dwellOriginX = Float.NaN
        dwellOriginY = Float.NaN
        dwellBlockedUntil = SystemClock.uptimeMillis() + DWELL_COOLDOWN_MS
        dwellLatched = false
        requireGazeExit = true
        lastProgress = 0f
        theater?.cursor(0f)
        onInputOwnershipChanged()
    }

    private fun configureRenderer() {
        val view = theater ?: return
        view.panels(visiblePanelRects(), cinema)
        view.videoMode(videoProjection, videoStereoLayout)
        view.videoRect(if (mainPanelIsVideo && !modalActive) panelRects["main"] else null)
        view.environment(
            if (cinema) TheaterEnvironment.VIRTUAL_CINEMA else TheaterEnvironment.BLACK,
        )
    }

    private fun onAim(x: Float, y: Float) {
        latestAimX = x
        latestAimY = y
        val target = visiblePanelAt(x, y)
        val now = SystemClock.uptimeMillis()
        if (target == null) {
            dwellTarget = null
            dwellStartedAt = 0L
            dwellOriginX = Float.NaN
            dwellOriginY = Float.NaN
            dwellLatched = false
            requireGazeExit = false
            setCursor(0f)
            return
        }
        // The video surface contains drag, double-tap, and gesture recognizers. Keep its
        // whole-panel dwell disabled while no modal is open. With a modal open, Flutter's
        // ModalBarrier routes the same ordinary pointer event to the visible modal layer.
        if (gazeDwellEnabled &&
            ((!modalActive && mainPanelIsVideo && target == "main") ||
                (modalActive && (!modalDwellEnabled || target != "main")))
        ) {
            dwellTarget = null
            dwellStartedAt = 0L
            dwellOriginX = Float.NaN
            dwellOriginY = Float.NaN
            dwellLatched = false
            requireGazeExit = false
            setCursor(0f)
            return
        }
        if (!gazeDwellEnabled) {
            dwellTarget = target
            dwellStartedAt = 0L
            dwellOriginX = x
            dwellOriginY = y
            requireGazeExit = false
            setCursor(0f)
            return
        }
        if (now < dwellBlockedUntil || requireGazeExit) {
            setCursor(0f)
            return
        }
        if (dwellLatched && target == dwellTarget) {
            setCursor(0f)
            return
        }

        val dx = x - dwellOriginX
        val dy = y - dwellOriginY
        if (target != dwellTarget || !dwellOriginX.isFinite() || dx * dx + dy * dy > GAZE_DRIFT_PX * GAZE_DRIFT_PX) {
            dwellTarget = target
            dwellStartedAt = now
            dwellOriginX = x
            dwellOriginY = y
            dwellLatched = false
            setCursor(0f)
            return
        }

        val progress = ((now - dwellStartedAt).toFloat() / dwellDurationMs)
            .coerceIn(0f, 1f)
        setCursor(progress)
        if (progress >= 1f) {
            dwellLatched = true
            publishGazeClick(x, y)
            setCursor(0f)
        }
    }

    private fun setCursor(progress: Float) {
        if (progress == lastProgress) return
        lastProgress = progress
        theater?.cursor(progress)
    }

    private fun visiblePanelRects(): Map<String, RectF> = when {
        panelRects.isNotEmpty() -> panelRects
        cinema -> DEFAULT_CINEMA_PANEL_RECTS
        else -> DEFAULT_PANEL_RECTS
    }

    private fun visiblePanelAt(x: Float, y: Float): String? {
        if (!x.isFinite() || !y.isFinite() ||
            x < 0f || x >= Theater.UI_WIDTH || y < 0f || y >= Theater.UI_HEIGHT
        ) return null
        return visiblePanelRects().entries.firstOrNull { (_, rect) -> rect.contains(x, y) }?.key
    }

    /**
     * Map the sampled atlas back into FlutterView's local physical pixels and deliver an
     * ordinary tap. Calling AccessibilityNodeInfo.performAction on nodes created directly by
     * a provider has no framework accessibility connection and cannot reliably route clicks.
     * The panel check is a visibility guard, not proof that the point is tappable. Flutter's
     * gesture hit testing remains responsible for choosing an enabled control.
     */
    private fun publishGazeClick(x: Float, y: Float): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper() || !active || theater == null ||
            visiblePanelAt(x, y) == null || (modalActive && visiblePanelAt(x, y) != "main") ||
            !flutterView.isAttachedToWindow ||
            !flutterView.isShown || !flutterSurface.isShown
        ) return false
        val atlasCrop = atlasSourceRect(flutterSurface.width, flutterSurface.height) ?: return false
        val surfaceLocation = IntArray(2)
        val viewLocation = IntArray(2)
        flutterSurface.getLocationOnScreen(surfaceLocation)
        flutterView.getLocationOnScreen(viewLocation)
        val screenX = surfaceLocation[0] + atlasCrop.left + x * atlasCrop.width() / Theater.UI_WIDTH
        val screenY = surfaceLocation[1] + atlasCrop.top + y * atlasCrop.height() / Theater.UI_HEIGHT
        val localX = screenX - viewLocation[0]
        val localY = screenY - viewLocation[1]
        if (!localX.isFinite() || !localY.isFinite() ||
            localX < 0f || localX >= flutterView.width || localY < 0f || localY >= flutterView.height
        ) return false
        val surfaceVisible = Rect()
        val viewVisible = Rect()
        if (!flutterSurface.getGlobalVisibleRect(surfaceVisible) ||
            !flutterView.getGlobalVisibleRect(viewVisible) ||
            !surfaceVisible.contains(screenX.toInt(), screenY.toInt()) ||
            !viewVisible.contains(screenX.toInt(), screenY.toInt())
        ) return false

        val downTime = SystemClock.uptimeMillis()
        val upTime = maxOf(SystemClock.uptimeMillis(), downTime + 1L)
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, localX, localY, 0)
        val up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, localX, localY, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        up.source = InputDevice.SOURCE_TOUCHSCREEN
        return try {
            val downAccepted = flutterView.dispatchTouchEvent(down)
            val upAccepted = flutterView.dispatchTouchEvent(up)
            dirty = true
            downAccepted && upAccepted
        } catch (error: RuntimeException) {
            // Never leave Flutter with a pressed pointer if dispatch fails partway through.
            up.action = MotionEvent.ACTION_CANCEL
            runCatching { flutterView.dispatchTouchEvent(up) }
            Log.w(TAG, "Flutter gaze tap was rejected", error)
            false
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private val captureTick = object : Runnable {
        override fun run() {
            val view = theater ?: return
            if (!active) return
            // Theater publishes changed aim points only. Keep stationary gaze dwell advancing
            // at the existing bounded capture cadence without enqueueing additional callbacks.
            if (latestAimX >= 0f && latestAimY >= 0f) onAim(latestAimX, latestAimY)
            val now = SystemClock.uptimeMillis()
            val interval = if (dirty) DIRTY_CAPTURE_INTERVAL_MS else IDLE_CAPTURE_INTERVAL_MS
            if (!copying && flutterSurface.width > 1 && flutterSurface.height > 1 &&
                flutterSurface.holder.surface.isValid && now - lastCaptureAt >= interval
            ) {
                capture(view, now)
            }
            if (theater === view && active) handler.postDelayed(this, CAPTURE_TICK_MS)
        }
    }

    private fun capture(view: Theater, now: Long) {
        val bitmap = frame ?: Bitmap.createBitmap(
            Theater.UI_WIDTH,
            Theater.UI_HEIGHT,
            Bitmap.Config.ARGB_8888,
        ).also { frame = it }
        val src = atlasSourceRect(flutterSurface.width, flutterSurface.height) ?: run {
            dirty = true
            return
        }
        copying = true
        frameBitmapInCopy = bitmap
        dirty = false
        lastCaptureAt = now
        try {
            PixelCopy.request(
                flutterSurface,
                src,
                bitmap,
                { copyResult ->
                    copying = false
                    if (frameBitmapInCopy === bitmap) frameBitmapInCopy = null
                    if (theater === view && active) {
                        if (copyResult == PixelCopy.SUCCESS) {
                            view.submit(bitmap)
                        } else {
                            dirty = true
                            Log.w(TAG, "Flutter Surface PixelCopy failed with code $copyResult")
                        }
                    } else if (frame !== bitmap && !bitmap.isRecycled) {
                        // exit() can race an in-flight PixelCopy. Recycle only after the system
                        // has finished writing to the destination bitmap.
                        bitmap.recycle()
                    }
                },
                handler,
            )
        } catch (error: IllegalArgumentException) {
            copying = false
            if (frameBitmapInCopy === bitmap) frameBitmapInCopy = null
            dirty = true
            Log.w(TAG, "Flutter Surface PixelCopy request was rejected", error)
        }
    }

    /**
     * Crop the centered 16:10 logical atlas from FlutterSurfaceView in physical pixels.
     * The Flutter atlas uses BoxFit contain, so this reproduces its centered fit without
     * stretching phone UI to the fixed compositor texture. PixelCopy scales that crop into
     * the 1440x900 destination bitmap.
     */
    private fun atlasSourceRect(surfaceWidth: Int, surfaceHeight: Int): Rect? {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return null
        val scale = min(
            surfaceWidth.toFloat() / Theater.UI_WIDTH,
            surfaceHeight.toFloat() / Theater.UI_HEIGHT,
        )
        val width = (Theater.UI_WIDTH * scale).roundToInt().coerceAtLeast(1)
        val height = (Theater.UI_HEIGHT * scale).roundToInt().coerceAtLeast(1)
        val left = ((surfaceWidth - width) / 2).coerceAtLeast(0)
        val top = ((surfaceHeight - height) / 2).coerceAtLeast(0)
        return Rect(
            left,
            top,
            (left + width).coerceAtMost(surfaceWidth),
            (top + height).coerceAtMost(surfaceHeight),
        ).takeIf { it.width() > 0 && it.height() > 0 }
    }

    private fun parsePanelRects(raw: Any?): Map<String, RectF> {
        val entries = raw as? List<*> ?: return emptyMap()
        return entries.mapNotNull { item ->
            val entry = item as? Map<*, *> ?: return@mapNotNull null
            val id = entry["id"] as? String ?: return@mapNotNull null
            val rect = (entry["atlasRect"] as? Map<*, *>) ?: entry
            fun number(key: String): Float? = (rect[key] as? Number)?.toFloat()
            val left = number("left") ?: return@mapNotNull null
            val top = number("top") ?: return@mapNotNull null
            val right = number("right") ?: return@mapNotNull null
            val bottom = number("bottom") ?: return@mapNotNull null
            id to RectF(left, top, right, bottom)
        }.toMap()
    }

    private fun restoreActivityChrome() {
        activity.requestedOrientation = originalOrientation
        WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
        activity.window.decorView.systemUiVisibility = originalSystemUiVisibility
    }

    private fun sameRects(first: Map<String, RectF>, second: Map<String, RectF>): Boolean =
        first.keys == second.keys && first.all { (key, rect) -> second[key] == rect }

    companion object {
        private const val TAG = "PiliBabelCardboard"
        private const val CAPTURE_TICK_MS = 32L
        private const val DIRTY_CAPTURE_INTERVAL_MS = 80L
        private const val IDLE_CAPTURE_INTERVAL_MS = 600L
        private const val DEFAULT_DWELL_DURATION_MS = 1_250L
        private const val MIN_DWELL_DURATION_MS = 500L
        private const val MAX_DWELL_DURATION_MS = 5_000L
        private const val DWELL_COOLDOWN_MS = 1_000L
        private const val GAZE_DRIFT_PX = 20f
        private val PANEL_IDS = setOf("main", "left", "right", "controls", "dock")
        private val DEFAULT_CONTROLLER_MAPPING = mapOf(
            "togglePlayback" to VrKeys.BUTTON_START,
            "seekBack" to VrKeys.BUTTON_L1,
            "seekForward" to VrKeys.BUTTON_R1,
            "previousVideo" to VrKeys.DPAD_LEFT,
            "nextVideo" to VrKeys.DPAD_RIGHT,
            "toggleDiscussion" to VrKeys.BUTTON_X,
            "scrollDiscussionUp" to VrKeys.DPAD_UP,
            "scrollDiscussionDown" to VrKeys.DPAD_DOWN,
            "showControllerSettings" to VrKeys.BUTTON_Y,
            "toggleCinema" to VrKeys.BUTTON_R2,
            "recenter" to VrKeys.BUTTON_SELECT,
            "back" to VrKeys.BUTTON_B,
        )
        private val ALLOWED_CONTROLLER_KEYS = setOf(
            VrKeys.DPAD_UP, VrKeys.DPAD_DOWN, VrKeys.DPAD_LEFT, VrKeys.DPAD_RIGHT,
            VrKeys.BUTTON_B, VrKeys.BUTTON_X, VrKeys.BUTTON_Y,
            VrKeys.BUTTON_L1, VrKeys.BUTTON_R1, VrKeys.BUTTON_L2, VrKeys.BUTTON_R2,
            VrKeys.BUTTON_START, VrKeys.BUTTON_SELECT, VrKeys.BUTTON_MODE,
        )
        private val DEFAULT_PANEL_RECTS = mapOf(
            "main" to RectF(345f, 20f, 1095f, 485f),
            "left" to RectF(5f, 20f, 325f, 645f),
            "right" to RectF(1115f, 20f, 1435f, 645f),
            "controls" to RectF(345f, 505f, 1095f, 650f),
            "dock" to RectF(345f, 675f, 1095f, 755f),
        )
        private val DEFAULT_CINEMA_PANEL_RECTS = mapOf(
            "main" to RectF(155f, 10f, 1285f, 645f),
            "controls" to RectF(155f, 675f, 1285f, 855f),
        )

        /**
         * Find the Flutter engine's SurfaceView without accepting arbitrary SurfaceViews.
         * The caller must create this host before adding its Cardboard surface to the tree.
         */
        fun findFlutterSurfaceView(root: View): SurfaceView? {
            if (root is com.google.cardboard.sdk.CardboardView) return null
            if (root is SurfaceView && root.javaClass.simpleName == "FlutterSurfaceView") {
                return root
            }
            if (root is ViewGroup) {
                for (index in 0 until root.childCount) {
                    val found = findFlutterSurfaceView(root.getChildAt(index))
                    if (found != null) return found
                }
            }
            return null
        }

        fun findFlutterView(root: View): View? {
            if (root is com.google.cardboard.sdk.CardboardView) return null
            if (root.javaClass.simpleName == "FlutterView") return root
            if (root is ViewGroup) {
                for (index in 0 until root.childCount) {
                    val found = findFlutterView(root.getChildAt(index))
                    if (found != null) return found
                }
            }
            return null
        }
    }
}
