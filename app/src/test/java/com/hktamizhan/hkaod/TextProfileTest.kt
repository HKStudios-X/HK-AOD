package com.hktamizhan.hkaod

import org.junit.Assert.*
import org.junit.Test

class TextProfileTest {
    private val available = setOf("system", "STYLE_20", "STYLE_24")
    @Test fun profilesHaveDistinctDefaultsAndStorage() {
        assertNotEquals(TextTarget.APP.prefix, TextTarget.AOD.prefix)
        assertEquals(TextProfile("system"), TextProfile.restore(TextTarget.APP, null, 100, null, available))
        assertEquals(TextProfile("STYLE_20"), TextProfile.restore(TextTarget.AOD, null, 100, null, available))
    }

    @Test fun restoresAllSizeAndWeightStops() {
        for (size in 85..125 step 5) for (weight in TextWeight.entries) {
            val result = TextProfile.restore(TextTarget.APP, "STYLE_24", size, weight.name, available)
            assertEquals("STYLE_24", result.face)
            assertEquals(size / 100f, result.scale, 0.0001f)
            assertEquals(weight, result.weight)
        }
    }

    @Test fun missingImportUsesDefaultFontButPreservesScaleAndWeight() {
        val result = TextProfile.restore(TextTarget.AOD, "custom", 110, "BOLD", available)
        assertEquals(TextProfile("STYLE_20", 110, TextWeight.BOLD), result)
        val custom = TextProfile.restore(TextTarget.APP, "custom", 90, "REGULAR", available + "custom")
        assertEquals(TextProfile("custom", 90, TextWeight.REGULAR), custom)
    }

    @Test fun invalidSavedValuesFallBackToReadableDefaults() {
        for (size in listOf(-5, 0, 84, 103, 130, Int.MAX_VALUE)) {
            assertEquals(TextProfile("system"), TextProfile.restore(TextTarget.APP, "missing", size, "?", available))
        }
    }
}
