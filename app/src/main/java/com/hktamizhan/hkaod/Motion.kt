package com.hktamizhan.hkaod

import kotlin.math.abs
import kotlin.math.sqrt

internal data class MotionThresholds(
    val gravity: Float = 9.81f,
    val lift: Float = 5f,
    val shake: Float = 12.5f
) {
    fun shakeAt(sensitivity: Float) = shake + (3f - sensitivity.coerceIn(1f, 5f)) * 1.25f
}

/** Measure the resting vector, including drift that a magnitude-only check would miss. */
internal class RestCalibration {
    private var count = 0
    private var sum = 0.0
    private var sumSquares = 0.0
    private var firstX = 0f
    private var firstY = 0f
    private var firstZ = 0f
    private var unstable = false

    fun sample(x: Float, y: Float, z: Float) {
        if (count == 0) {
            firstX = x
            firstY = y
            firstZ = z
        }
        val dx = x - firstX
        val dy = y - firstY
        val dz = z - firstZ
        if (dx * dx + dy * dy + dz * dz > 0.8f * 0.8f) unstable = true
        val magnitude = sqrt((x * x + y * y + z * z).toDouble())
        sum += magnitude
        sumSquares += magnitude * magnitude
        count++
    }

    fun result(): MotionThresholds? {
        if (count < 60 || unstable) return null
        val mean = sum / count
        val noise = sqrt((sumSquares / count - mean * mean).coerceAtLeast(0.0))
        if (mean !in 8.8..10.8 || noise !in 0.0..0.20) return null
        // Bounded margins above the measured noise floor, in m/s².
        return MotionThresholds(
            mean.toFloat(),
            (5.0 + 2 * noise).toFloat(),
            (12.5 + 5 * noise).toFloat()
        )
    }
}

internal enum class Gesture { LIFT, SHAKE, WAVE }

/** All timestamps are monotonic SensorEvent times, in milliseconds. */
internal class MotionDetector(
    private val thresholds: MotionThresholds,
    private val liftEnabled: Boolean,
    private val shakeEnabled: Boolean,
    sensitivity: Float
) {
    private val shakeThreshold = thresholds.shakeAt(sensitivity)
    private val gravityScale = 9.81f / thresholds.gravity
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var lastSample = -1L
    private var lastRest = -1L
    private var direction = 0
    private var flips = 0
    private var firstSpike = 0L
    private var cooldownUntil = 0L

    fun detect(x: Float, y: Float, z: Float, now: Long): Gesture? {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) {
            lastSample = -1L
            return null
        }
        if (lastSample < 0 || now < lastSample || now - lastSample > 500L) {
            // Seed with the actual orientation. The first sample is never a shake.
            gx = x
            gy = y
            gz = z
            lastRest = -1L
            direction = 0
            flips = 0
        }
        lastSample = now
        gx = 0.8f * gx + 0.2f * x
        gy = 0.8f * gy + 0.2f * y
        gz = 0.8f * gz + 0.2f * z
        if (now < cooldownUntil) return null

        val magnitude = sqrt(x * x + y * y + z * z) * gravityScale
        val gesture = when {
            shakeEnabled && horizontalShake(x - gx, y - gy, z - gz, now) -> Gesture.SHAKE
            liftEnabled && lifted(magnitude, y, z, now) -> Gesture.LIFT
            else -> return null
        }
        lastRest = -1L
        direction = 0
        flips = 0
        cooldownUntil = now + 1000L
        return gesture
    }

    private fun lifted(magnitude: Float, rawY: Float, rawZ: Float, now: Long): Boolean {
        // An impact or free fall must not carry an armed lift into a new pose.
        if (magnitude < 4f || magnitude > 16f) lastRest = -1L
        if (magnitude !in 8.5f..11.5f) return false
        val x = gx * gravityScale
        val y = gy * gravityScale
        val z = gz * gravityScale
        // Filter lag after a jolt can resemble a flat phone even after it has
        // moved. Require the current reading to agree before arming a lift.
        val flat = z > 8.5f && abs(y) < 3f && rawZ * gravityScale > 8.5f && abs(rawY * gravityScale) < 3f
        val inverted = y < -7.5f && rawY * gravityScale < -7.5f
        if (flat || inverted) {
            lastRest = now
            return false
        }
        return lastRest >= 0 && now - lastRest <= 1500L &&
            y in thresholds.lift..9.5f && z in 1.5f..8f && abs(x) < 4.5f
    }

    private fun horizontalShake(x: Float, y: Float, z: Float, now: Long): Boolean {
        val strength = abs(x)
        if (strength < shakeThreshold || strength <= 1.5f * abs(y) || strength <= 1.5f * abs(z)) {
            return false
        }
        val sign = if (x > 0f) 1 else -1
        if (direction == 0 || now - firstSpike > 500L) {
            firstSpike = now
            flips = 0
        } else if (direction != sign) {
            flips++
        }
        direction = sign
        return flips >= 2
    }
}

internal enum class PocketEvent { CONFIRMED, RELEASED }

/**
 * Sustained proximity cover = phone in a pocket.
 *
 * A proximity sensor is on-change: while the phone stays covered it reports
 * nothing, so confirmation cannot rely on a second event. The caller arms a
 * timer on the near event and calls [checkTimeout] when it fires; a far event
 * that arrives after the confirm delay also counts as a confirmed pocket.
 * A cover shorter than [confirmMs] is a wave-length cover, never a pocket.
 */
internal class PocketDetector(maxRange: Float, val confirmMs: Long = 800L) {
    private val nearLimit = if (maxRange > 0f) maxRange * 0.7f else 1f
    private var coveredSince = -1L

    var pocketed = false
        private set

    /** True while the sensor is covered and a confirmation timer should run. */
    val covering: Boolean get() = coveredSince >= 0L

    /** Duration of the most recently ended cover, in ms (0 if none ended). */
    var lastCoverMs = 0L
        private set

    fun detect(distance: Float, now: Long): PocketEvent? {
        if (!distance.isFinite() || distance < 0f) return null
        if (distance < nearLimit) {
            if (coveredSince < 0L) coveredSince = now
            return maybeConfirm(now)
        }
        val wasPocketed = pocketed
        lastCoverMs = if (coveredSince >= 0L) now - coveredSince else 0L
        val coveredLongEnough = coveredSince >= 0L && lastCoverMs >= confirmMs
        coveredSince = -1L
        pocketed = false
        return if (wasPocketed || coveredLongEnough) PocketEvent.RELEASED else null
    }

    // Re-subscribing during a cover must not restart its 800 ms countdown.
    fun remainingMs(now: Long) = (confirmMs - (now - coveredSince)).coerceAtLeast(0L)

    // With wave enabled, an 800–999 ms cover must not fall between wave
    // detection and the one-second minimum for pocket-only wakes.
    fun shouldWakeOnRelease(waveEnabled: Boolean) =
        lastCoverMs >= if (waveEnabled) confirmMs else 1_000L

    /** Timer entry point: confirms the pocket once the cover is old enough. */
    fun checkTimeout(now: Long): PocketEvent? = maybeConfirm(now)

    private fun maybeConfirm(now: Long): PocketEvent? {
        if (pocketed || coveredSince < 0L || now - coveredSince < confirmMs) return null
        pocketed = true
        return PocketEvent.CONFIRMED
    }
}

/** An on-change sensor can report only one near and one far event per wave. */
internal class WaveDetector(maxRange: Float) {
    private val nearLimit = if (maxRange > 0f) maxRange * 0.7f else 1f
    private var coveredAt = -1L
    private var cooldownUntil = 0L

    fun detect(distance: Float, now: Long): Gesture? {
        if (!distance.isFinite() || distance < 0f) return null
        if (distance < nearLimit) {
            if (coveredAt < 0 && now >= cooldownUntil) coveredAt = now
            return null
        }
        val start = coveredAt
        coveredAt = -1L
        if (start < 0 || now - start !in 30L..900L) return null
        cooldownUntil = now + 1000L
        return Gesture.WAVE
    }
}
