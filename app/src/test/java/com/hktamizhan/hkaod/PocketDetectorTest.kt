package com.hktamizhan.hkaod

import org.junit.Assert.*
import org.junit.Test

class PocketDetectorTest {
    private val near = 0f
    private val far = 5f

    @Test fun waveAndPocketShareReleasesWithoutLosingTheNextWave() {
        val pocket = PocketDetector(5f)
        val wave = WaveDetector(5f)
        for (cover in listOf(800L, 811L, 900L, 999L, 1000L, 5000L)) {
            val start = cover * 10_000L
            pocket.detect(near, start)
            wave.detect(near, start)
            assertEquals(PocketEvent.CONFIRMED, pocket.checkTimeout(start + 800))
            assertEquals(PocketEvent.RELEASED, pocket.detect(far, start + cover))
            wave.detect(far, start + cover)
            assertTrue(pocket.shouldWakeOnRelease(waveEnabled = true))
            assertEquals(cover >= 1000L, pocket.shouldWakeOnRelease(waveEnabled = false))
            wave.detect(near, start + cover + 1100)
            assertEquals(Gesture.WAVE, wave.detect(far, start + cover + 1300))
        }
    }

    @Test fun duplicateNearDoesNotDelayConfirmation() {
        val detector = PocketDetector(5f)
        detector.detect(near, 2000)
        detector.detect(near, 2700)
        assertEquals(100L, detector.remainingMs(2700))
        assertEquals(0L, detector.remainingMs(2850))
        assertEquals(PocketEvent.CONFIRMED, detector.checkTimeout(2850))
    }

    @Test fun briefCoverUnderConfirmReleasesQuietly() {
        val d = PocketDetector(5f)
        d.detect(near, 1_000L)
        assertNull(d.detect(far, 1_700L)) // 700ms wave-length cover
        assertFalse(d.pocketed)
        assertEquals(700L, d.lastCoverMs)
    }

    @Test fun sustainedCoverConfirmsOnceViaTimeout() {
        val d = PocketDetector(5f)
        assertNull(d.detect(near, 1_000L))
        assertTrue(d.covering)
        assertNull(d.checkTimeout(1_799L))
        assertEquals(PocketEvent.CONFIRMED, d.checkTimeout(1_800L))
        assertTrue(d.pocketed)
        assertNull(d.checkTimeout(5_000L)) // no duplicate confirmation
        assertEquals(PocketEvent.RELEASED, d.detect(far, 6_000L))
        assertFalse(d.pocketed)
        assertFalse(d.covering)
        assertEquals(5_000L, d.lastCoverMs)
    }

    @Test fun longCoverReleasingWithoutTimeoutStillCountsAsPocket() {
        val d = PocketDetector(5f)
        d.detect(near, 1_000L)
        assertEquals(PocketEvent.RELEASED, d.detect(far, 1_900L)) // 900ms
        assertEquals(900L, d.lastCoverMs)
    }

    @Test fun coverTimerResetsBetweenCovers() {
        val d = PocketDetector(5f)
        d.detect(near, 1_000L)
        d.detect(far, 1_500L)
        d.detect(near, 10_000L)
        assertNull(d.checkTimeout(10_799L))
        assertEquals(PocketEvent.CONFIRMED, d.checkTimeout(10_800L))
    }

    @Test fun invalidReadingsIgnored() {
        val d = PocketDetector(5f)
        assertNull(d.detect(Float.NaN, 1_000L))
        assertNull(d.detect(-1f, 2_000L))
        assertFalse(d.covering)
        assertNull(d.detect(far, 3_000L)) // far with no cover
        assertEquals(0L, d.lastCoverMs)
    }

    @Test fun nearThresholdUsesSeventyPercentOfMaxRange() {
        val d = PocketDetector(10f)
        assertNull(d.detect(7.5f, 1_000L)) // at/above 70% limits counts as far
        assertFalse(d.covering)
        d.detect(6.9f, 2_000L)
        assertTrue(d.covering)
    }
}
