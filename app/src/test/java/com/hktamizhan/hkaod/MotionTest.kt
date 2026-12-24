package com.hktamizhan.hkaod

import org.junit.Assert.*
import org.junit.Test

class MotionTest {
    private fun calibrate(noise: Float, gravity: Float = 9.72f): MotionThresholds {
        val calibration = RestCalibration()
        repeat(150) { calibration.sample(0f, gravity + if (it % 2 == 0) noise else -noise, 0f) }
        return checkNotNull(calibration.result())
    }

    @Test fun thresholdsAdaptToNoiseAndGravity() {
        val quiet = calibrate(0.01f)
        val noisy = calibrate(0.14f)
        assertEquals(9.72f, quiet.gravity, 0.001f)
        assertTrue(noisy.lift > quiet.lift)
        assertTrue(noisy.shake > quiet.shake)
        assertTrue(quiet.shakeAt(5f) < quiet.shakeAt(1f))
        assertEquals(quiet.shakeAt(5f), quiet.shakeAt(99f), 0f)
    }

    @Test fun rejectIncompleteUnstableAndInvalidReadings() {
        val few = RestCalibration()
        repeat(30) { few.sample(0f, 0f, 9.8f) }
        assertNull(few.result())
        for (value in listOf(0f, 25f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val invalid = RestCalibration()
            repeat(150) { invalid.sample(0f, 0f, value) }
            assertNull(invalid.result())
        }
        val rotated = RestCalibration()
        repeat(75) { rotated.sample(9.8f, 0f, 0f) }
        repeat(75) { rotated.sample(0f, 9.8f, 0f) }
        assertNull(rotated.result())
    }

    @Test fun singleImpulseNeverWakes() {
        val detector = MotionDetector(MotionThresholds(), true, true, 5f)
        for (t in 0L..3000L step 20) {
            assertNull(detector.detect(0f, 0f, if (t == 1000L) 30f else 9.81f, t))
        }
    }

    private fun motion(lift: Boolean = true, shake: Boolean = true, sensitivity: Float = 3f) =
        MotionDetector(MotionThresholds(), lift, shake, sensitivity)

    @Test fun faceUpAndInvertedRestBothArmPortraitLift() {
        for (inverted in listOf(false, true)) {
            val detector = motion()
            if (inverted) detector.detect(0f, -9.81f, 0f, 0)
            else detector.detect(0f, 0f, 9.81f, 0)
            val events = (60L..2400L step 60).mapNotNull { detector.detect(0f, 7f, 6.87f, it) }
            assertEquals(listOf(Gesture.LIFT), events)
        }
    }

    @Test fun smoothConstantGravityTiltWakes() {
        val detector = motion()
        val events = (0L..1200L step 60).mapNotNull { t ->
            val angle = Math.toRadians((t / 12.0).coerceAtMost(55.0))
            detector.detect(0f, 9.81f * kotlin.math.sin(angle).toFloat(),
                9.81f * kotlin.math.cos(angle).toFloat(), t)
        }
        assertEquals(listOf(Gesture.LIFT), events)
    }

    @Test fun noLiftWithoutRecentRestOrWithInvalidOrientation() {
        for (start in listOf(0f, -9.81f)) {
            val detector = motion()
            detector.detect(0f, 0f, start, 0)
            for (t in 60L..1200L step 60) assertNull(detector.detect(0f, 7f, 7f, t))
        }
        val sideways = motion()
        sideways.detect(0f, 0f, 9.81f, 0)
        for (t in 60L..1200L step 60) assertNull(sideways.detect(7f, 6f, 3f, t))
        val stale = motion()
        stale.detect(0f, 0f, 9.81f, 0)
        for (t in 60L..2400L step 60) assertNull(stale.detect(0f, 4f, 8.95f, t))
        for (t in 2460L..3300L step 60) assertNull(stale.detect(0f, 7f, 7f, t))
    }

    @Test fun dropsAndImpactsDoNotWake() {
        for (impact in listOf(0f, 30f)) {
            val detector = motion()
            detector.detect(0f, 0f, 9.81f, 0)
            detector.detect(0f, 0f, impact, 60)
            for (t in 120L..1200L step 60) assertNull(detector.detect(0f, 7f, 7f, t))
        }
    }

    @Test fun twoHorizontalReversalsInEitherDirectionAndCooldown() {
        for (sign in listOf(1f, -1f)) {
            val detector = motion()
            detector.detect(0f, 9.81f, 0f, 0)
            val events = (1L..6L).mapNotNull { i ->
                detector.detect((if (i % 2L == 0L) 18f else -18f) * sign, 9.81f, 0f, i * 120)
                    ?.also { assertEquals(3L, i) }
            }
            assertEquals(listOf(Gesture.SHAKE), events)
        }
    }

    @Test fun rejectsVerticalDiagonalForwardAndSlowShakes() {
        for ((x, y, z) in listOf(Triple(0f, 24f, 0f), Triple(18f, 18f, 0f),
            Triple(0f, 0f, 22f), Triple(18f, 0f, 18f), Triple(10f, 0f, 0f))) {
            val detector = motion()
            detector.detect(0f, 9.81f, 0f, 0)
            for (i in 1L..5L) {
                val sign = if (i % 2L == 0L) 1f else -1f
                assertNull(detector.detect(x * sign, 9.81f + y * sign, z * sign, i * 100))
            }
        }
        val slow = motion()
        slow.detect(0f, 9.81f, 0f, 0)
        for (i in 1L..4L) assertNull(slow.detect(if (i % 2L == 0L) 20f else -20f, 9.81f, 0f, i * 300))
    }

    @Test fun respectsSensitivityAndGestureSwitches() {
        fun flick(detector: MotionDetector): Gesture? {
            detector.detect(0f, 9.81f, 0f, 0)
            detector.detect(14f, 9.81f, 0f, 100)
            detector.detect(-14f, 9.81f, 0f, 200)
            return detector.detect(14f, 9.81f, 0f, 300)
        }
        assertEquals(Gesture.SHAKE, flick(motion(sensitivity = 5f)))
        assertNull(flick(motion(sensitivity = 1f)))
        assertNull(flick(motion(shake = false, sensitivity = 5f)))
        val detector = motion(lift = false)
        detector.detect(0f, 0f, 9.81f, 0)
        for (t in 60L..1200L step 60) assertNull(detector.detect(0f, 7f, 7f, t))
    }

    @Test fun shakeNeedsTwoFlipsInsideOneWindow() {
        val detector = motion()
        detector.detect(0f, 9.81f, 0f, 0)
        assertNull(detector.detect(20f, 9.81f, 0f, 100))
        assertNull(detector.detect(21f, 9.81f, 0f, 150))
        assertNull(detector.detect(-20f, 9.81f, 0f, 350))
        assertEquals(Gesture.SHAKE, detector.detect(24f, 9.81f, 0f, 600))
    }

    @Test fun rejectsMissingSamplesAndFallsBeforeTilt() {
        val detector = motion()
        detector.detect(0f, 0f, 9.81f, 0)
        for (t in 800L..1800L step 60) assertNull(detector.detect(0f, 7f, 7f, t))
        detector.detect(0f, 0f, 9.81f, 2500)
        detector.detect(Float.NaN, 0f, 0f, 2560)
        for (t in 2620L..3900L step 60) assertNull(detector.detect(0f, 7f, 7f, t))
    }

    @Test fun binaryProximitySensorSupportsBothTimingLimits() {
        for (duration in listOf(30L, 900L)) {
            val detector = WaveDetector(1f)
            assertNull(detector.detect(1f, 0))
            assertNull(detector.detect(0f, 20))
            assertEquals(Gesture.WAVE, detector.detect(1f, 20 + duration))
        }
    }

    @Test fun waveRequiresBriefCoverAndRelease() {
        val sensor = WaveDetector(5f)
        assertNull(sensor.detect(5f, 0))
        assertNull(sensor.detect(0f, 60))
        assertNull(sensor.detect(0f, 110))
        assertEquals(Gesture.WAVE, sensor.detect(5f, 200))
        assertNull(sensor.detect(0f, 240))
        assertNull(sensor.detect(5f, 350))
        assertNull(sensor.detect(0f, 1500))
        assertNull(sensor.detect(5f, 1510))
        assertNull(sensor.detect(0f, 1600))
        assertNull(sensor.detect(5f, 2600))
        assertNull(sensor.detect(0f, 3000))
        assertEquals(Gesture.WAVE, sensor.detect(5f, 3100))
    }
}
