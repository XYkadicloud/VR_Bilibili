package com.example.pilinara.vr

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import io.flutter.plugin.common.MethodChannel
import java.lang.reflect.Method

/**
 * Owns JNI global references for mpv's Android wid, following media-kit's MIT-licensed
 * MediaKitAndroidHelper contract at commit 34610dafebdd20550dacb41c98a99fd06949f9c7.
 * The original decoded frame goes directly into Theater's OES texture.
 */
internal class CardboardVideoOutput(
    private val channel: MethodChannel,
    private val theater: () -> Theater?,
    private val isEnabled: () -> Boolean,
    private val configureFormat: (VideoProjection, VideoStereoLayout) -> Unit,
) {
    private data class Lease(
        val token: Long,
        val owner: String,
        val baseSurface: Surface,
        val surface: Surface,
        val wid: Long,
        var retiring: Boolean = false,
        var firstFrameSent: Boolean = false,
        var releaseScheduled: Boolean = false,
        var afterRelease: (() -> Unit)? = null,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val leases = mutableMapOf<Long, Lease>()
    private var primarySurface: Surface? = null
    private var current: Lease? = null
    private var nextToken = 0L
    private var acquisition = 0L
    private var lastEnabled = false
    private var disposed = false
    private var newGlobalObjectRef: Method? = null
    private var deleteGlobalObjectRef: Method? = null

    fun install() {
        channel.setMethodCallHandler { call, result ->
            try {
                check(!disposed || call.method == "releaseOutput") {
                    "Cardboard video output is shutting down"
                }
                val args = call.arguments as? Map<*, *>
                when (call.method) {
                    "acquireOutput" -> {
                        val width = (args?.get("width") as? Number)?.toInt() ?: 0
                        val height = (args?.get("height") as? Number)?.toInt() ?: 0
                        val owner = args?.get("owner") as? String
                            ?: throw IllegalArgumentException("A video owner is required")
                        require(width in 1..16384 && height in 1..16384 && owner.isNotEmpty()) {
                            "A video owner and valid decoded dimensions are required"
                        }
                        acquire(owner, width, height, result)
                    }
                    "releaseOutput" -> {
                        val token = (args?.get("token") as? Number)?.toLong()
                        val owner = args?.get("owner") as? String
                        val lease = token?.let(leases::get)
                        if (lease != null && lease.owner == owner) release(lease)
                        result.success(true)
                    }
                    "configureVideo" -> {
                        val projection = VideoProjection.valueOf(args?.get("projection") as String)
                        val stereo = VideoStereoLayout.valueOf(args?.get("stereoLayout") as String)
                        configureFormat(projection, stereo)
                        result.success(true)
                    }
                    else -> result.notImplemented()
                }
            } catch (error: Throwable) {
                Log.w(TAG, "Cardboard video method ${call.method} failed", error)
                result.error("cardboard_video", error.message, null)
            }
        }
    }

    fun surfaceAvailable(surface: Surface?) {
        if (disposed) return
        primarySurface = surface
        acquisition++
        notifyStateChanged(force = true)
    }

    /** Called before Theater releases the old SurfaceTexture, including EGL context loss. */
    fun surfaceRetiring(surface: Surface, afterRelease: () -> Unit) {
        if (primarySurface === surface) primarySurface = null
        acquisition++
        val affected = leases.values.filter { it.baseSurface === surface }
        if (affected.isEmpty()) {
            afterRelease()
            return
        }
        var remaining = affected.size
        for (lease in affected) {
            val previous = lease.afterRelease
            lease.afterRelease = {
                previous?.invoke()
                remaining--
                if (remaining == 0) afterRelease()
            }
            retire(lease)
        }
    }

    fun notifyStateChanged(force: Boolean = false) {
        if (disposed) return
        val enabled = isEnabled() && primarySurface?.isValid == true
        if (!force && enabled == lastEnabled) return
        lastEnabled = enabled
        if (!enabled) {
            current?.let(::retire)
        }
        channel.invokeMethod("outputChanged", mapOf("available" to enabled))
    }

    /** Keep releaseOutput available until Dart has detached every leased Surface. */
    fun dispose() {
        if (disposed) return
        disposed = true
        primarySurface = null
        acquisition++
        leases.values.toList().forEach(::retire)
        uninstallIfIdle()
    }

    private fun uninstallIfIdle() {
        if (disposed && leases.isEmpty()) channel.setMethodCallHandler(null)
    }

    fun firstVideoFrame() {
        val lease = current ?: return
        if (!lease.retiring && !lease.firstFrameSent) {
            lease.firstFrameSent = true
            channel.invokeMethod("videoFrameAvailable", mapOf("token" to lease.token))
        }
    }

    private fun acquire(owner: String, width: Int, height: Int, result: MethodChannel.Result) {
        val view = theater()
        val base = primarySurface
        if (!isEnabled() || view == null || base?.isValid != true) {
            result.success(null)
            return
        }
        val existing = current
        if (existing != null && existing.owner != owner) {
            retire(existing)
            result.success(null)
            return
        }
        // Wait for the previous owner to acknowledge detachment before a new
        // producer connects to the same SurfaceTexture.
        if (leases.values.any { it.baseSurface === base && it.retiring && !it.releaseScheduled }) {
            result.success(null)
            return
        }
        val request = ++acquisition
        var answered = false
        val timeout = Runnable {
            if (!answered) {
                answered = true
                result.success(null)
            }
        }
        fun respond(data: Map<String, Long>?) {
            if (answered) return
            answered = true
            mainHandler.removeCallbacks(timeout)
            result.success(data)
        }
        // A paused/lost EGL context must never hold Dart's player output lock indefinitely.
        mainHandler.postDelayed(timeout, 2_000L)
        view.sizeVideoOutput(width, height) { sized ->
            if (answered) return@sizeVideoOutput
            if (!sized || request != acquisition || !isEnabled() || primarySurface !== base) {
                respond(null)
                return@sizeVideoOutput
            }
            val reusable = current?.takeIf { !it.retiring && it.owner == owner && it.baseSurface === base }
            if (reusable != null) {
                respond(payload(reusable))
                return@sizeVideoOutput
            }
            view.createVideoSurface { surface ->
                if (answered || surface == null || request != acquisition || !isEnabled() || primarySurface !== base) {
                    surface?.release()
                    respond(null)
                    return@createVideoSurface
                }
                try {
                    ensureJniHelper()
                    val wid = (newGlobalObjectRef!!.invoke(null, surface) as Number).toLong()
                    check(wid != 0L) { "media-kit returned an empty global Surface reference" }
                    val lease = Lease(++nextToken, owner, base, surface, wid)
                    leases[lease.token] = lease
                    current = lease
                    view.requestVideoFrameNotification()
                    respond(payload(lease))
                } catch (error: Throwable) {
                    surface.release()
                    if (!answered) {
                        answered = true
                        mainHandler.removeCallbacks(timeout)
                        result.error("cardboard_video_surface", error.message, null)
                    }
                }
            }
        }
    }

    private fun payload(lease: Lease) = mapOf("wid" to lease.wid, "token" to lease.token)

    private fun retire(lease: Lease) {
        if (lease.retiring) return
        lease.retiring = true
        if (current === lease) current = null
        channel.invokeMethod("outputChanged", mapOf(
            "available" to false,
            "retiredToken" to lease.token,
        ), object : MethodChannel.Result {
            override fun success(result: Any?) {
                if (result == true) release(lease)
            }
            override fun error(code: String, message: String?, details: Any?) {
                Log.w(TAG, "Video owner did not acknowledge Surface retirement: $code")
            }
            override fun notImplemented() {
                Log.w(TAG, "Video owner has no Surface retirement handler")
            }
        })
    }

    private fun release(lease: Lease) {
        if (leases[lease.token] !== lease || lease.releaseScheduled) return
        lease.releaseScheduled = true
        if (current === lease) current = null
        // Property acceptance does not prove that mpv's video thread has drained. Retain
        // the old producer and JNI global reference for the same 5s grace period used by
        // media-kit's VideoOutput.dispose instead of releasing immediately after wid=0.
        mainHandler.postDelayed({
            leases.remove(lease.token)
            runCatching { deleteGlobalObjectRef?.invoke(null, lease.wid) }
                .onFailure { Log.w(TAG, "Unable to delete media-kit global Surface reference", it) }
            lease.surface.release()
            lease.afterRelease?.invoke()
            uninstallIfIdle()
        }, 5_000L)
        if (isEnabled() && primarySurface?.isValid == true) {
            // Publish after the releaseOutput method response so Dart can leave its output lock.
            mainHandler.post { notifyStateChanged(force = true) }
        }
    }

    private fun ensureJniHelper() {
        if (newGlobalObjectRef != null) return
        val helper = Class.forName("com.alexmercerind.mediakitandroidhelper.MediaKitAndroidHelper")
        newGlobalObjectRef = helper.getDeclaredMethod("newGlobalObjectRef", Any::class.java).apply {
            isAccessible = true
        }
        deleteGlobalObjectRef = helper.getDeclaredMethod("deleteGlobalObjectRef", java.lang.Long.TYPE).apply {
            isAccessible = true
        }
    }

    companion object {
        private const val TAG = "VrBiliVideoOutput"
    }
}
