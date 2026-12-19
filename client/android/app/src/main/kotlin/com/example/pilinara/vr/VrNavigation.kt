// OpenNOW-VR r11 · MIT · see OPENNOW_LICENSE.txt
package com.example.pilinara.vr

import kotlin.math.abs
import kotlin.math.max

/** Normalize only controller aliases. Preserve the original event for the cloud. */
internal fun vrShortcutKey(key: Int, controller: Boolean): Int = when {
    !controller -> key
    key == android.view.KeyEvent.KEYCODE_MENU -> VrKeys.BUTTON_START
    key == VrKeys.BACK -> VrKeys.BUTTON_SELECT
    key == android.view.KeyEvent.KEYCODE_ENTER || key == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
        key == VrKeys.DPAD_CENTER -> VrKeys.BUTTON_A
    else -> key
}

internal fun vrUiKey(key: Int): Int = if (key == VrKeys.BUTTON_SELECT) VrKeys.BACK else key

/** The compositor and the controller always follow the same screen. Only GAME accepts cloud input. */
enum class VrContent {
    APP, GAME, GAME_UI;

    companion object {
        internal fun resolve(ready: Boolean, overlay: Boolean, dialog: Boolean): VrContent = when {
            !ready -> APP
            overlay || dialog -> GAME_UI
            else -> GAME
        }
    }
}

/**
 * If a button changes owners (e.g. B closes a menu) its release must not activate a different
 * screen or reach the cloud. Track by device so two pads can use the same button independently.
 */
internal class VrButtonOwnership {
    private val held = mutableMapOf<Long, Long>()
    private val draining = mutableMapOf<Long, Long>()

    fun changeOwner() {
        draining.putAll(held)
        held.clear()
    }

    fun reset() {
        held.clear()
        draining.clear()
    }

    fun disconnect(device: Int) {
        held.keys.removeAll { (it shr 32).toInt() == device }
        draining.keys.removeAll { (it shr 32).toInt() == device }
    }

    val isDraining: Boolean get() = draining.isNotEmpty()

    fun consume(
        device: Int, key: Int, action: Int, repeat: Int, track: Boolean = true,
        localUi: Boolean = false, canceled: Boolean = false, downTime: Long = 0L,
        cancelPrevious: () -> Unit = {},
    ): Boolean {
        val id = (device.toLong() shl 32) or (key.toLong() and 0xffffffffL)
        val activation = localUi && (key == VrKeys.BUTTON_A || key == VrKeys.DPAD_CENTER ||
            key == VrKeys.BUTTON_B || key == VrKeys.BUTTON_SELECT || key == VrKeys.BUTTON_START || key == VrKeys.BACK ||
            key == android.view.KeyEvent.KEYCODE_ESCAPE)
        val previous = held[id]
        // A delayed repeat or release from a lost press must not cancel its replacement.
        if (downTime > 0L && previous != null && downTime < previous) return true
        when (action) {
            VrKeys.ACTION_UP -> {
                held.remove(id)
                if (draining.remove(id) != null) return true
                if (activation && canceled && previous != null) cancelPrevious()
                return activation && (previous == null || canceled)
            }
            VrKeys.ACTION_DOWN -> {
                val oldOwner = draining[id]
                if (oldOwner != null) {
                    if (repeat > 0 || (downTime > 0L && downTime <= oldOwner)) return true
                    draining.remove(id)
                }
                if (repeat > 0 && (activation || (track && previous == null))) return true
                if (previous != null && repeat == 0) {
                    // No UP was delivered. Clear just this key's latch and any pending shortcut.
                    if (downTime > previous) cancelPrevious() else return true
                }
                if (track && repeat == 0) held[id] = downTime
            }
        }
        return false
    }
}

/** One reusable record per pad. A held direction belongs to the old window until centred.
 * Keep hat and stick independent so a new input, the triggers and the camera still work. */
internal class VrNavigationAxes {
    var x = 0f
        private set
    var y = 0f
        private set
    var hatX = 0f
        private set
    var hatY = 0f
        private set
    private var blockStick = false
    private var blockHat = false
    val waitingForCenter get() = blockStick || blockHat

    fun changeOwner(deadZone: Float) {
        blockStick = blockStick || max(abs(x), abs(y)) >= deadZone
        blockHat = blockHat || max(abs(hatX), abs(hatY)) >= 0.5f
    }

    fun update(x: Float, y: Float, hatX: Float, hatY: Float, deadZone: Float) {
        if (max(abs(x), abs(y)) < deadZone) blockStick = false
        if (max(abs(hatX), abs(hatY)) < 0.5f) blockHat = false
        this.x = if (blockStick) 0f else x
        this.y = if (blockStick) 0f else y
        this.hatX = if (blockHat) 0f else hatX
        this.hatY = if (blockHat) 0f else hatY
    }
}

/** A hat wins over stick drift. A diagonal produces one focus move, with hysteresis at centre. */
internal class VrUiStick {
    var key: Int? = null
        private set
    private var owner: Int? = null

    fun reset() {
        key = null
        owner = null
    }

    fun cancel(device: Int): Boolean {
        if (owner != device) return false
        reset()
        return true
    }

    /** True on a new direction or a release. A second controller cannot cancel the first. */
    fun update(device: Int, hatX: Float, hatY: Float, x: Float, y: Float, deadZone: Float): Boolean {
        if (owner != null && owner != device) return false
        val next = direction(hatX, hatY, 0.5f) ?: direction(
            x, y, if (key == null) max(0.45f, deadZone) else max(0.32f, deadZone * 0.8f),
        )
        if (next == key) return false
        key = next
        owner = if (next != null) device else null
        return true
    }

    private fun direction(x: Float, y: Float, threshold: Float): Int? = when {
        !x.isFinite() || !y.isFinite() || max(abs(x), abs(y)) < threshold -> null
        abs(x) > abs(y) -> if (x < 0f) VrKeys.DPAD_LEFT else VrKeys.DPAD_RIGHT
        y < 0f -> VrKeys.DPAD_UP
        else -> VrKeys.DPAD_DOWN
    }
}
