package dev.vrbili

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.PixelCopy
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.vrbili.ui.VrBiliUiState
import dev.vrbili.vr.*
import kotlin.math.min

/** Mirrors OpenNOW-VR r11 VrWorkspace: sample the app window underneath the separate GL surface. */
internal class Headset(
    private val activity: Activity, private val root: FrameLayout, private val panel: ComposeView,
    private val movie: Movie, private val vm: BilibiliViewModel
) {
    private val handler = Handler(Looper.getMainLooper())
    private var theater: Theater? = null
    private var videoRect: Rect? = null
    private val spatialRects = linkedMapOf<String, Rect>()
    private var cinema = false
    private val targets = linkedMapOf<String, Pair<Rect, () -> Unit>>()
    private val dwell = Dwell()
    private var aimX = -1f
    private var aimY = -1f
    private var active = false
    private var frame: Bitmap? = null
    private var copying = false
    private var dirty = true
    private var lastCapture = 0L
    private val observer = android.view.ViewTreeObserver.OnDrawListener { dirty = true }
    private val bars get() = WindowCompat.getInsetsController(activity.window, root)
    private val loc = IntArray(2)

    fun video(rect: Rect?) { videoRect = rect; dirty = true }

    fun spatialPanel(id: String, rect: Rect?) {
        if (rect == null) spatialRects.remove(id) else spatialRects[id] = rect
        dirty = true
    }

    fun activateAim(): Boolean {
        if (theater == null) return false
        hit()?.value?.second?.invoke()
        block()
        return true
    }

    fun target(id: String, rect: Rect?, action: (() -> Unit)?) {
        if (rect == null || action == null) targets.remove(id) else targets[id] = rect to action
    }

    fun toggle() {
        if (theater != null) { close(); return }
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        val view = try {
            lateinit var owner: Theater
            owner = Theater(activity, { surface ->
                if (theater === owner) movie.output(surface)
            }, { x, y -> aimX = x; aimY = y })
            owner
        } catch (error: LinkageError) {
            restore()
            vm.announce("Cardboard 组件加载失败，请核对 APK 架构")
            return
        }
        theater = view
        videoRect = null
        aimX = -1f
        aimY = -1f
        block()
        vm.setVrEnabled(true)
        root.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
        root.addOnLayoutChangeListener(resize)
        fit()
        root.viewTreeObserver.addOnDrawListener(observer)
        view.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) { hit()?.value?.second?.invoke(); block() }
            true
        }
        configure(vm.uiState.value)
        resume()
    }

    private val resize = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }

    private fun fit() {
        if (theater == null || root.width == 0 || root.height == 0) return
        val scale = min(root.width / 1440f, root.height / 900f)
        val w = (1440 * scale).toInt()
        val h = (900 * scale).toInt()
        if (panel.layoutParams.width != w || panel.layoutParams.height != h) {
            panel.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
            dirty = true
        }
    }

    fun configure(state: VrBiliUiState) {
        val view = theater ?: return
        view.videoMode(when (state.projectionLabel) {
            "180°" -> VideoProjection.PANORAMA_180
            "360°" -> VideoProjection.PANORAMA_360
            else -> VideoProjection.CINEMA
        }, when (state.stereoLabel) {
            "左右" -> VideoStereoLayout.SIDE_BY_SIDE
            "上下" -> VideoStereoLayout.TOP_BOTTOM
            else -> VideoStereoLayout.MONO
        })
        cinema = state.cinemaMode && (state.activeVideo != null || state.feedMode)
        view.environment(if (cinema && state.environmentLabel == "影院") TheaterEnvironment.VIRTUAL_CINEMA else TheaterEnvironment.BLACK)
        if (state.activeVideo == null && !state.feedMode) video(null)
    }

    fun recenter() { block(); theater?.recenter() }
    fun block() { dwell.block(SystemClock.uptimeMillis()); theater?.cursor(0f) }

    private fun hit(): Map.Entry<String, Pair<Rect, () -> Unit>>? {
        panel.getLocationInWindow(loc)
        val x = aimX * panel.width / 1440f + loc[0]
        val y = aimY * panel.height / 900f + loc[1]
        return targets.entries.filter {
            val r = it.value.first
            x > r.left + 3 && x < r.right - 3 && y > r.top + 3 && y < r.bottom - 3
        }.minByOrNull { it.value.first.width * it.value.first.height }
    }

    private val tick = object : Runnable {
        override fun run() {
            val view = theater ?: return
            if (!active) return
            val now = SystemClock.uptimeMillis()
            val entry = hit()
            if (dwell.step(now, entry?.key, aimX, aimY)) entry?.value?.second?.invoke()
            if (theater !== view || !active) return
            view.cursor(dwell.progress)
            if (!copying && panel.width > 1 && panel.height > 1 &&
                now - lastCapture >= (if (dirty) 65L else 600L)) {
                dirty = false
                lastCapture = now
                capture(view)
            }
            handler.postDelayed(this, 32)
        }
    }

    private fun capture(view: Theater) {
        val bitmap = frame ?: Bitmap.createBitmap(1440, 900, Bitmap.Config.ARGB_8888).also { frame = it }
        panel.getLocationInWindow(loc)
        val x = loc[0]
        val y = loc[1]
        val sx = 1440f / panel.width
        val sy = 900f / panel.height
        val region = android.graphics.Rect(x, y, x + panel.width, y + panel.height)
        val rect = videoRect?.let { RectF((it.left-x)*sx, (it.top-y)*sy, (it.right-x)*sx, (it.bottom-y)*sy) }
        val windows = spatialRects.mapValues { (_, r) ->
            RectF((r.left-x)*sx, (r.top-y)*sy, (r.right-x)*sx, (r.bottom-y)*sy)
        }
        val fullscreen = cinema
        fun publish() {
            if (theater !== view || !active) return
            view.videoRect(rect)
            view.panels(windows, fullscreen)
            view.submit(bitmap, vm.uiState.value.panorama)
        }
        if (Build.VERSION.SDK_INT >= 26) {
            copying = true
            try {
                PixelCopy.request(activity.window, region, bitmap, { result ->
                    copying = false
                    if (result == PixelCopy.SUCCESS) publish() else dirty = true
                }, handler)
            } catch (_: IllegalArgumentException) { copying = false; dirty = true }
        } else {
            val canvas = Canvas(bitmap)
            canvas.scale(sx, sy)
            panel.draw(canvas)
            publish()
        }
    }

    fun resume() {
        if (theater == null || active) return
        active = true
        block()
        theater?.start()
        handler.post(tick)
    }

    fun pause() {
        active = false
        handler.removeCallbacks(tick)
        theater?.pause()
    }

    private fun restore() {
        bars.show(WindowInsetsCompat.Type.systemBars())
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        panel.layoutParams = FrameLayout.LayoutParams(-1, -1)
        vm.setVrEnabled(false)
    }

    fun close() {
        val view = theater ?: return
        theater = null
        active = false
        handler.removeCallbacks(tick)
        root.removeOnLayoutChangeListener(resize)
        if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnDrawListener(observer)
        movie.output(null)
        view.dispose()
        root.removeView(view)
        frame = null
        videoRect = null
        spatialRects.clear()
        restore()
    }
}
