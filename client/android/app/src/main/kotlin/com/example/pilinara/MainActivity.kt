package com.example.pilinara

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import com.example.pilinara.vr.CardboardVrHost
import com.example.pilinara.vr.VrButtonOwnership
import com.example.pilinara.vr.VrNavigationAxes
import com.example.pilinara.vr.VrUiStick
import com.ryanheise.audioservice.AudioServiceActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : AudioServiceActivity() {
    private lateinit var methodChannel: MethodChannel
    private lateinit var cardboardChannel: MethodChannel
    private lateinit var cardboardVideoChannel: MethodChannel
    private var cardboardHost: CardboardVrHost? = null
    // Adapted from OpenNOW-VR r11's local UI input ownership path.
    private val cardboardButtons = VrButtonOwnership()
    private val cardboardAxes = mutableMapOf<Int, VrNavigationAxes>()
    private val cardboardStick = VrUiStick()
    private var axisPress: AxisPress? = null
    private val physicalDirections = mutableSetOf<Long>()
    private val lastDirectionAt = mutableMapOf<Long, Long>()

    private data class AxisPress(val device: Int, val key: Int, val downTime: Long)

    /**
     * 投屏（DLNA/SSDP）用的组播锁。
     *
     * Android 7.0 起，Wi-Fi 驱动进入省电模式后会丢弃所有组播/广播帧，不持锁的话
     * M-SEARCH 根本发不出去、设备的应答也收不到，表现为「投屏一直转圈然后没有设备」。
     * 必须持有强引用，否则锁会被 GC 回收而失效。
     * 需配合 AndroidManifest 里的 CHANGE_WIFI_MULTICAST_STATE 权限。
     */
    private var multicastLock: WifiManager.MulticastLock? = null

    private fun acquireMulticastLock(): Boolean {
        if (multicastLock?.isHeld == true) return true
        return try {
            // 用 Context.WIFI_SERVICE 常量而不是裸 WIFI_SERVICE：Kotlin 不继承
            // Java 的静态成员，未限定名能否解析取决于编译器，限定写法一定成立。
            val wifiManager = applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager == null) {
                false
            } else {
                multicastLock = wifiManager.createMulticastLock("pili-dlna").apply {
                    setReferenceCounted(false)
                    acquire()
                }
                true
            }
        } catch (_: Throwable) {
            // 拿不到锁不应让应用崩溃；投屏会搜不到设备，但其余功能正常。
            multicastLock = null
            false
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
            // 忽略：释放失败无需处理，进程回收时系统会回收。
        }
        multicastLock = null
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        methodChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "PiliNara")
        cardboardChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "PiliNara/CardboardVR",
        )
        cardboardVideoChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "PiliNara/CardboardVideo",
        )
        methodChannel.setMethodCallHandler { call, result ->
            when (call.method) {
                "acquireMulticastLock" -> result.success(acquireMulticastLock())

                "releaseMulticastLock" -> {
                    releaseMulticastLock()
                    result.success(true)
                }

                else -> result.notImplemented()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (AndroidHelper.isFoldable) {
            AndroidHelper.ToDart.onConfigurationChanged?.run()
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        installCardboardHostIfReady()
        cardboardHost?.resume()
    }

    private fun installCardboardHostIfReady() {
        if (cardboardHost != null || !::cardboardChannel.isInitialized ||
            !::cardboardVideoChannel.isInitialized) return
        val content = findViewById<ViewGroup>(android.R.id.content) ?: return
        val flutterSurface = CardboardVrHost.findFlutterSurfaceView(content) ?: return
        val flutterView = CardboardVrHost.findFlutterView(content) ?: return
        val root = content as? FrameLayout ?: return
        CardboardVrHost(
            this, root, flutterSurface, flutterView, cardboardChannel,
            videoChannel = cardboardVideoChannel,
            onInputOwnershipChanged = ::changeCardboardInputOwner,
        ).also { host ->
            cardboardHost = host
            host.installChannelHandler()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val host = cardboardHost
        if (host?.isInVrSession == true && isCardboardKey(event.keyCode)) {
            val id = directionId(event.deviceId, event.keyCode)
            if (event.keyCode in directionKeys) {
                if (event.action == KeyEvent.ACTION_DOWN) physicalDirections.add(id)
                if (event.action == KeyEvent.ACTION_UP) physicalDirections.remove(id)
                if (axisPress?.let {
                        it.device == event.deviceId && it.key == event.keyCode
                    } == true) return true
            }
            if (cardboardButtons.consume(
                    event.deviceId, event.keyCode, event.action, event.repeatCount,
                    localUi = true, canceled = event.isCanceled, downTime = event.downTime,
                )) return true
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !event.isCanceled) {
                // A number of pads emit both a HAT MotionEvent and a DPAD KeyEvent.
                // They describe one press and must produce one list move.
                val fromAxes = axisPress?.let {
                    it.device == event.deviceId && it.key == event.keyCode
                } == true
                if (!fromAxes) dispatchCardboardAction(event.keyCode, event.deviceId)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val host = cardboardHost
        val controller = event.isFromSource(InputDevice.SOURCE_JOYSTICK) ||
            event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
            event.isFromSource(InputDevice.SOURCE_DPAD)
        if (host?.isInVrSession != true || !controller) {
            return super.dispatchGenericMotionEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseAxisPress()
            cardboardStick.cancel(event.deviceId)
            cardboardAxes.remove(event.deviceId)
            cardboardButtons.disconnect(event.deviceId)
            physicalDirections.removeAll { (it shr 32).toInt() == event.deviceId }
            return true
        }
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return true
        val axes = cardboardAxes.getOrPut(event.deviceId) { VrNavigationAxes() }
        val deadZone = maxOf(
            NAVIGATION_DEAD_ZONE,
            event.device?.getMotionRange(MotionEvent.AXIS_X, event.source)?.flat ?: 0f,
            event.device?.getMotionRange(MotionEvent.AXIS_Y, event.source)?.flat ?: 0f,
        )
        axes.update(
            event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y),
            event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            deadZone,
        )
        if (cardboardStick.update(
                event.deviceId, axes.hatX, axes.hatY, axes.x, axes.y, deadZone,
            )) {
            releaseAxisPress()
            cardboardStick.key?.let { key ->
                if (directionId(event.deviceId, key) in physicalDirections) return@let
                val now = SystemClock.uptimeMillis()
                val press = AxisPress(event.deviceId, key, now)
                axisPress = press
                if (!cardboardButtons.consume(
                        press.device, press.key, KeyEvent.ACTION_DOWN, 0,
                        localUi = true, downTime = press.downTime,
                    ) && directionId(press.device, press.key) !in physicalDirections) {
                    dispatchCardboardAction(key, event.deviceId)
                }
            }
        }
        return true
    }

    private fun dispatchCardboardAction(key: Int, device: Int) {
        val host = cardboardHost ?: return
        if (key in directionKeys) {
            val id = directionId(device, key)
            val now = SystemClock.uptimeMillis()
            val previous = lastDirectionAt[id]
            if (previous != null && now - previous < DIRECTION_DUPLICATE_MS) return
            lastDirectionAt[id] = now
        }
        when (key) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> host.activateAim()
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE ->
                cardboardChannel.invokeMethod("onControllerAction", mapOf("action" to "back"))
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                host.blockGaze()
                cardboardChannel.invokeMethod("onControllerAction", mapOf("action" to "togglePlayback"))
            }
            else -> host.controllerActionFor(key)?.let { action ->
                host.blockGaze()
                if (action == "recenter") host.recenter()
                else cardboardChannel.invokeMethod("onControllerAction", mapOf("action" to action))
            }
        }
    }

    private fun isCardboardKey(key: Int): Boolean = key in cardboardKeys ||
        cardboardHost?.controllerActionFor(key) != null

    private fun releaseAxisPress() {
        val press = axisPress ?: return
        axisPress = null
        cardboardButtons.consume(
            press.device, press.key, KeyEvent.ACTION_UP, 0,
            localUi = true, downTime = press.downTime,
        )
    }

    private fun changeCardboardInputOwner() {
        releaseAxisPress()
        cardboardButtons.changeOwner()
        cardboardAxes.values.forEach { it.changeOwner(NAVIGATION_DEAD_ZONE) }
        cardboardStick.reset()
    }

    private fun directionId(device: Int, key: Int): Long =
        (device.toLong() shl 32) or (key.toLong() and 0xffffffffL)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    override fun onStart() {
        super.onStart()
        // 整个前台期间持锁，保证任何时刻进入投屏都能收到 SSDP 应答。
        acquireMulticastLock()
    }

    override fun onPause() {
        changeCardboardInputOwner()
        cardboardHost?.pause()
        super.onPause()
    }

    override fun onStop() {
        releaseMulticastLock()
        super.onStop()
    }

    override fun onDestroy() {
        val host = cardboardHost
        host?.dispose()
        cardboardHost = null
        if (::cardboardChannel.isInitialized) {
            cardboardChannel.setMethodCallHandler(null)
        }
        // A live host retains releaseOutput until mpv acknowledges Surface detachment.
        // With no host, no video leases were ever created.
        if (host == null && ::cardboardVideoChannel.isInitialized) {
            cardboardVideoChannel.setMethodCallHandler(null)
        }
        releaseMulticastLock()
        stopService(Intent(this, com.ryanheise.audioservice.AudioService::class.java))
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        AndroidHelper.ToDart.onUserLeaveHint?.run()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration?
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        AndroidHelper.isPipMode = isInPictureInPictureMode
        methodChannel.invokeMethod("onPipChanged", isInPictureInPictureMode)
    }

    private companion object {
        const val NAVIGATION_DEAD_ZONE = .42f
        const val DIRECTION_DUPLICATE_MS = 90L
        val directionKeys = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )
        val cardboardKeys = setOf(
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
        )
    }
}
