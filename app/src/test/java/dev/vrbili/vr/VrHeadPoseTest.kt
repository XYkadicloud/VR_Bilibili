// OpenNOW-VR r11 · MIT · see OPENNOW_LICENSE.txt
package dev.vrbili.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class VrHeadPoseTest {

    /** Rotation of `angle` radians around +Y, encoded as (x, y, z, w). */
    private fun quaternion(angle: Float): FloatArray {
        val half = angle / 2f
        return floatArrayOf(0f, sin(half), 0f, cos(half))
    }

    private fun assertEqualsMatrix(expected: FloatArray, actual: FloatArray, delta: Float = 1e-5f) {
        for (i in 0 until VrMatrix4.SIZE) {
            assertEquals("matrix element $i", expected[i], actual[i], delta)
        }
    }

    @Test
    fun identityQuaternionGivesIdentityMatrix() {
        assertEqualsMatrix(
            VrMatrix4.identity(),
            VrHeadPose.scaledRotation(floatArrayOf(0f, 0f, 0f, 1f), 1f),
            delta = 1e-6f,
        )
    }

    @Test
    fun zeroSensitivityLocksTheView() {
        val actual = VrHeadPose.scaledRotation(quaternion(1.2f), 0f)
        assertEqualsMatrix(VrMatrix4.identity(), actual, delta = 0f)
    }

    @Test
    fun negativeSensitivityAlsoLocksTheView() {
        val actual = VrHeadPose.scaledRotation(quaternion(1.2f), -3f)
        assertEqualsMatrix(VrMatrix4.identity(), actual, delta = 0f)
    }

    @Test
    fun unitSensitivityReproducesTheExactRotation() {
        val angle = 1.0f
        assertEqualsMatrix(
            VrMatrix4.rotation(0f, 1f, 0f, angle),
            VrHeadPose.scaledRotation(quaternion(angle), 1f),
        )
    }

    @Test
    fun sensitivityScalesTheRotationAngle() {
        val angle = 1.0f
        assertEqualsMatrix(
            VrMatrix4.rotation(0f, 1f, 0f, angle * 0.5f),
            VrHeadPose.scaledRotation(quaternion(angle), 0.5f),
        )
        assertEqualsMatrix(
            VrMatrix4.rotation(0f, 1f, 0f, angle * 1.5f),
            VrHeadPose.scaledRotation(quaternion(angle), 1.5f),
        )
    }

    @Test
    fun unnormalisedQuaternionIsNormalisedFirst() {
        val q = quaternion(0.8f).map { it * 5f }.toFloatArray()
        assertEqualsMatrix(
            VrMatrix4.rotation(0f, 1f, 0f, 0.8f),
            VrHeadPose.scaledRotation(q, 1f),
        )
    }

    @Test
    fun negatedQuaternionDescribesTheSameRotation() {
        val q = quaternion(0.8f)
        val negated = q.map { -it }.toFloatArray()
        assertEqualsMatrix(
            VrHeadPose.scaledRotation(q, 1f),
            VrHeadPose.scaledRotation(negated, 1f),
        )
    }

    @Test
    fun zeroQuaternionFallsBackToIdentity() {
        assertEqualsMatrix(
            VrMatrix4.identity(),
            VrHeadPose.scaledRotation(FloatArray(4), 1f),
            delta = 0f,
        )
    }

    @Test
    fun rejectsShortQuaternion() {
        assertThrows(IllegalArgumentException::class.java) {
            VrHeadPose.scaledRotation(FloatArray(3), 1f)
        }
    }

    // --- Zero-allocation render-loop path ----------------------------------------------------

    @Test
    fun scaledRotationIntoMatchesAllocatingVariantAndReusesTheArray() {
        val q = quaternion(0.7f)
        val out = FloatArray(VrMatrix4.SIZE)
        val returned = VrHeadPose.scaledRotationInto(out, q, 0.5f)
        assertEqualsMatrix(VrHeadPose.scaledRotation(q, 0.5f), out)
        assertTrue("scaledRotationInto must write into the caller's array", returned === out)
    }

    @Test
    fun viewRotationIsTheInverseOfScaledRotation() {
        val q = quaternion(0.9f)
        val view = VrHeadPose.viewRotationInto(FloatArray(VrMatrix4.SIZE), q, 1f)
        val forward = VrHeadPose.scaledRotation(q, 1f)
        assertEqualsMatrix(VrMatrix4.identity(), VrMatrix4.multiply(forward, view))
        assertEqualsMatrix(VrMatrix4.identity(), VrMatrix4.multiply(view, forward))
    }

    @Test
    fun viewRotationAtZeroSensitivityIsIdentity() {
        assertEqualsMatrix(
            VrMatrix4.identity(),
            VrHeadPose.viewRotationInto(FloatArray(VrMatrix4.SIZE), quaternion(1.2f), 0f),
        )
    }

    @Test
    fun scaledRotationIntoOverwritesStaleValuesOnIdentity() {
        val out = FloatArray(VrMatrix4.SIZE).also { it.fill(9f) }
        VrHeadPose.scaledRotationInto(out, floatArrayOf(0f, 0f, 0f, 1f), 1f)
        assertEqualsMatrix(VrMatrix4.identity(), out, delta = 0f)
    }

    /** Compose the reference direction with a nod about the viewer's own horizontal axis. */
    private fun nod(from: FloatArray, radians: Float): FloatArray {
        val c = cos(radians / 2)
        val s = sin(radians / 2)
        val (x, y, z, w) = from
        return floatArrayOf(x * c + w * s, y * c + z * s, z * c - y * s, w * c - x * s)
    }

    @Test
    fun lookingUpAfterTurningAndRecenteringKeepsTheScreenLevel() {
        for (degrees in listOf(90, -90, 45, -120, 180)) {
            val center = quaternion(Math.toRadians(degrees.toDouble()).toFloat())
            val actual = VrHeadPose.viewRotationInto(FloatArray(16), nod(center, 0.4f), center, 1f)
            // Points (0, 0, -1) and (1, 0, -1) stay at the same height. The center moves down.
            assertEquals("Unexpected roll at yaw=$degrees", 0f, actual[1], 1e-5f)
            assertEquals("Unexpected pan at yaw=$degrees", 0f, actual[8], 1e-5f)
            assertEquals("Nod direction at yaw=$degrees", -sin(0.4f), -actual[9], 1e-5f)
            assertEqualsMatrix(VrMatrix4.rotation(1f, 0f, 0f, -0.4f), actual)
        }
    }

    @Test
    fun tiltedCentersAndOppositeQuaternionSignsPreserveLocalPitchAndSensitivity() {
        val center = floatArrayOf(-0.2f, 0.7f, 0.1f, -0.5f)
        val flipped = nod(center, -0.55f).map { -it }.toFloatArray()
        val out = FloatArray(16)
        assertTrue(out === VrHeadPose.viewRotationInto(out, flipped, center, 1.5f))
        assertEqualsMatrix(VrMatrix4.rotation(1f, 0f, 0f, 0.55f * 1.5f), out)
        VrHeadPose.viewRotationInto(out, center, center, 1f)
        assertEqualsMatrix(VrMatrix4.identity(), out)
    }

    @Test
    fun smallHeadMotionsRemainVisibleEvenWhenWHasRoundedToOne() {
        assertEqualsMatrix(
            VrMatrix4.rotation(0f, 1f, 0f, 0.0002f),
            VrHeadPose.scaledRotation(quaternion(0.0002f), 1f),
            delta = 1e-7f,
        )
    }

    @Test
    fun invalidRotationCannotIntroduceNonFiniteMatrixValues() {
        val center = quaternion(0.7f)
        val out = FloatArray(16)
        for (invalid in floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            val bad = floatArrayOf(invalid, 0f, 0f, 1f)
            assertEqualsMatrix(VrMatrix4.identity(), VrHeadPose.viewRotationInto(out, bad, center, 1f))
            assertEqualsMatrix(VrMatrix4.identity(), VrHeadPose.viewRotationInto(out, center, bad, 1f))
            assertEqualsMatrix(VrMatrix4.identity(), VrHeadPose.scaledRotation(center, invalid))
        }
    }

    @Test
    fun startupSkipsTheUnalignedSdkPoseAndAnUnstableBasis() {
        val pose = VrFramePose()
        repeat(8) {
            pose.beginFrame(floatArrayOf(-0.70710677f, 0f, 0f, 0.70710677f), 1, true, 1f)
            assertEqualsMatrix(VrMatrix4.identity(), pose.view)
        }
        val center = quaternion(1.15f)
        pose.beginFrame(quaternion(-1.6f), 1, true, 1f)
        pose.beginFrame(quaternion(-1.59f), 1, true, 1f)
        pose.beginFrame(center, 1, true, 1f)
        pose.beginFrame(center.map { -it }.toFloatArray(), 1, true, 1f)
        pose.beginFrame(center, 1, true, 1f)
        assertEqualsMatrix(VrMatrix4.identity(), pose.view)
        pose.beginFrame(nod(center, 0.3f), 1, true, 1f)
        assertEqualsMatrix(VrMatrix4.rotation(1f, 0f, 0f, -0.3f), pose.view)
    }

    @Test
    fun reversingLandscapeDiscardsTheTransitionSampleAndResetsTheBasis() {
        val pose = VrFramePose()
        for (displayRotation in listOf(1, 3, 1)) {
            val center = quaternion(if (displayRotation == 1) 1f else -1f)
            pose.beginFrame(quaternion(2f), displayRotation, true, 1f)
            assertEqualsMatrix(VrMatrix4.identity(), pose.view)
            repeat(3) { pose.beginFrame(center, displayRotation, true, 1f) }
            assertEqualsMatrix(VrMatrix4.identity(), pose.view)
            pose.beginFrame(nod(center, 0.36f), displayRotation, true, 0.5f)
            assertEqualsMatrix(VrMatrix4.rotation(1f, 0f, 0f, -0.18f), pose.view)
        }
    }

    @Test
    fun crossThreadRecenterBetweenEyesWaitsForACompleteValidFrame() {
        val pose = VrFramePose()
        val center = quaternion(0.5f)
        repeat(4) { pose.beginFrame(center, 1, true, 1f) }
        pose.beginFrame(quaternion(1.1f), 1, true, 1f)
        val firstEye = pose.view.clone()
        assertEqualsMatrix(VrMatrix4.rotation(0f, 1f, 0f, -0.6f), firstEye)
        Thread { pose.requestRecenter() }.apply { start() }.join()
        assertEqualsMatrix(firstEye, pose.view, delta = 0f)
        for (bad in listOf(FloatArray(4), quaternion(Float.NaN), floatArrayOf(0f, 1f, 1f, 1f))) {
            pose.beginFrame(bad, 1, true, 1f)
            assertEqualsMatrix(firstEye, pose.view, delta = 0f)
        }
        val next = quaternion(-1.3f)
        pose.beginFrame(next, 1, true, 1f)
        assertEqualsMatrix(VrMatrix4.identity(), pose.view)
        pose.beginFrame(nod(next, -0.2f), 1, true, 1f)
        assertEqualsMatrix(VrMatrix4.rotation(1f, 0f, 0f, 0.2f), pose.view)
    }

    @Test
    fun disabledTrackingStaysCenteredAndStillAcceptsRecenter() {
        val pose = VrFramePose()
        repeat(4) { pose.beginFrame(quaternion(0f), 3, true, 1f) }
        pose.beginFrame(quaternion(0.5f), 3, true, 1f)
        pose.beginFrame(FloatArray(4), 3, false, 1f)
        assertEqualsMatrix(VrMatrix4.identity(), pose.view)
        pose.requestRecenter()
        val next = quaternion(0.9f)
        pose.beginFrame(next, 3, false, 1f)
        assertEqualsMatrix(VrMatrix4.identity(), pose.view)
        pose.beginFrame(nod(next, 0.25f), 3, true, 1f)
        assertEqualsMatrix(VrMatrix4.rotation(1f, 0f, 0f, -0.25f), pose.view)
    }

    @Test
    fun halfTurnHasNoSignAmbiguityWithFractionalSensitivity() {
        val q = floatArrayOf(0f, 0f, 1f, 0f)
        assertEqualsMatrix(
            VrHeadPose.scaledRotation(q, 0.5f),
            VrHeadPose.scaledRotation(q.map { -it }.toFloatArray(), 0.5f),
        )
    }
}

