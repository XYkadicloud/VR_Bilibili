/*
 * Portions derived from OpenNOW-VR. Copyright (c) 2025 Zortos.
 * Licensed under the MIT License. See OPENNOW_LICENSE.txt in this package.
 */
package com.example.pilinara.vr

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Converts a Cardboard HeadTransform quaternion into a view rotation matrix with an adjustable
 * sensitivity. Pure Kotlin so it can be unit tested.
 *
 * The host separately maps the view direction to a dwell target in UI coordinates.
 *
 * All matrix writers use caller-owned buffers.
 */
object VrHeadPose {
    /**
     * @param quaternion (x, y, z, w) as produced by HeadTransform.getQuaternion(float[], 0)
     * @param sensitivity 0 = fixed view (identity), 1 = exact head rotation, >1 = amplified
     * @return column-major head-to-world rotation. Render with [viewRotationInto].
     */
    fun scaledRotation(quaternion: FloatArray, sensitivity: Float): FloatArray =
        scaledRotationInto(FloatArray(VrMatrix4.SIZE), quaternion, sensitivity)

    /**
     * Zero-allocation VIEW rotation = inverse of [scaledRotationInto].
     *
     * Cardboard's `HeadTransform.getHeadView()` is the camera-to-head (inverse) transform, and
     * `CardboardView.Eye.applyHeadView()` computes `eyeFromHead * headView`. Using the FORWARD
     * rotation as the view matrix makes the screen follow the head instead of staying fixed in
     * space (no depth / "stuck to your face"). VrTheaterRenderer must use this function.
     */
    fun viewRotationInto(out: FloatArray, quaternion: FloatArray, sensitivity: Float): FloatArray {
        scaledRotationInto(out, quaternion, sensitivity)
        return VrMatrix4.transposeRotationInto(out, out)
    }

    /**
     * Computes the relative rotation from [centerQuaternion] to [currentQuaternion], applies
     * [sensitivity], and writes the VIEW matrix (inverse of the forward rotation) into [out].
     * This is used for "recenter" — the stored center orientation becomes the new forward.
     */
    fun viewRotationInto(
        out: FloatArray,
        currentQuaternion: FloatArray,
        centerQuaternion: FloatArray,
        sensitivity: Float,
    ): FloatArray {
        require(currentQuaternion.size >= 4 && centerQuaternion.size >= 4)
        // HeadTransform exposes head-to-world quaternions. Map a point from the centered
        // scene into world space, then into the current head frame: inverse(now) * center.
        // Swapping the order would turn a local nod into roll after a 90-degree yaw.
        val (x, y, z, w) = currentQuaternion
        val (cx, cy, cz, cw) = centerQuaternion
        // Hamilton product in scalar/vector form. Positive scale cancels in atan2 below.
        return rotation(
            out,
            w * cx - cw * x + (cy * z - cz * y),
            w * cy - cw * y + (cz * x - cx * z),
            w * cz - cw * z + (cx * y - cy * x),
            w * cw + x * cx + y * cy + z * cz,
            sensitivity,
        )
    }

    /** Zero-allocation variant. Writes the rotation into [out] and returns it. */
    fun scaledRotationInto(
        out: FloatArray,
        quaternion: FloatArray,
        sensitivity: Float,
    ): FloatArray {
        require(quaternion.size >= 4) { "quaternion needs 4 components" }
        return rotation(out, quaternion[0], quaternion[1], quaternion[2], quaternion[3], sensitivity)
    }

    private fun rotation(
        out: FloatArray,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
        sensitivity: Float,
    ): FloatArray {
        val axisLength = sqrt(x * x + y * y + z * z)
        if (!axisLength.isFinite() || axisLength < 1e-7f || !w.isFinite() ||
            !sensitivity.isFinite() || sensitivity <= 0f
        ) {
            return VrMatrix4.identityInto(out)
        }
        // atan2 retains small nods even when w has rounded to 1. Choose the shortest arc
        // and a deterministic axis at an exact half turn, including q and -q.
        val reverse = when {
            w != 0f -> w < 0f
            x != 0f -> x < 0f
            y != 0f -> y < 0f
            else -> z < 0f
        }
        val angle = 2f * atan2(axisLength, abs(w)) * sensitivity
        if (!angle.isFinite()) return VrMatrix4.identityInto(out)
        return VrMatrix4.rotationInto(out, x, y, z, if (reverse) -angle else angle)
    }
}

/**
 * The renderer owns one instance. Only [requestRecenter] crosses threads. The GL thread
 * updates [view] once per Cardboard frame, before drawing either eye.
 */
internal class VrFramePose {
    val view = VrMatrix4.identity()
    private val requested = AtomicBoolean(false)
    private val center = FloatArray(4)
    private var rotation = -1
    private var ready = false
    private var stableFrames = 0

    fun requestRecenter() {
        requested.set(true)
    }

    fun beginFrame(sample: FloatArray, displayRotation: Int, tracking: Boolean, sensitivity: Float) {
        if (displayRotation != rotation) {
            // CardboardViewApi already remaps the sensor axes. head_tracker.cc applies its
            // change-of-viewport correction *after* producing the first sample in a new basis.
            rotation = displayRotation
            ready = false
            stableFrames = 0
            VrMatrix4.identityInto(view)
            return
        }
        if (!tracking) VrMatrix4.identityInto(view)
        val (x, y, z, w) = sample
        val norm2 = x * x + y * y + z * z + w * w
        if (!norm2.isFinite() || norm2 !in 0.9f..1.1f) {
            // Preserve the last usable view and leave a pending tap queued.
            stableFrames = 0
            return
        }
        if (!ready) {
            // In Cardboard 1.36, before the EKF receives gravity, all viewport orientations
            // give the same head view (a +90 degree rotation about X). It can persist for
            // several frames. Remain centered until the tracker leaves that initial state.
            if (abs(x + w) < 1e-6f && abs(y) < 1e-6f && abs(z) < 1e-6f) {
                stableFrames = 0
                return
            }
            // Require three samples within five degrees of the first one. A sudden SDK
            // correction starts a new candidate. No filtering is applied during tracking.
            val dot = x * center[0] + y * center[1] + z * center[2] + w * center[3]
            val length = sqrt(norm2)
            if (stableFrames == 0 || abs(dot) < 0.9990482f * length) {
                for (i in 0..3) center[i] = sample[i] / length
                stableFrames = 1
                return
            }
            stableFrames++
            if (stableFrames < 3) return
            ready = true
            requested.set(true)
        }
        if (requested.getAndSet(false)) sample.copyInto(center, endIndex = 4)
        if (tracking) VrHeadPose.viewRotationInto(view, sample, center, sensitivity)
    }
}
