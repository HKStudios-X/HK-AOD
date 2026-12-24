package com.hktamizhan.hkaod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageArtTest {
    @Test fun explicitStackWinsOverAutomaticLanding() {
        assertEquals(2, aodLandingPage(viewStack = true, plugged = true, musicFirst = true))
        assertEquals(2, aodLandingPage(viewStack = true, plugged = false, musicFirst = true))
        assertEquals(3, aodLandingPage(viewStack = false, plugged = true, musicFirst = true))
        assertEquals(1, aodLandingPage(viewStack = false, plugged = false, musicFirst = true))
        assertEquals(0, aodLandingPage(viewStack = false, plugged = false, musicFirst = false))
    }

    @Test fun chargingAndMusicHaveSeparateAssetsAndPreferences() {
        val music = PageArt.Music
        val charging = PageArt.Charging
        assertEquals("charging_art", charging.prefKey)
        assertEquals("music_art", music.prefKey)
        assertEquals(listOf("Core", "Cells", "Circuit", "Wireless"), charging.options.map { it.key })
        val resources = (charging.options + music.options).map { it.res }
        assertEquals(resources.size, resources.distinct().size)
        for (page in PageArt.entries) {
            assertTrue(page.options.all { page.resolve(it.key) == it })
        }
    }

    @Test fun oldChargingChoicesFallBackToCoreWithoutChangingMusic() {
        for (key in listOf("Vinyl", "Spectrum", "Orbit", "Cassette")) {
            assertEquals("Core", PageArt.Charging.resolve(key).key)
            assertEquals(key, PageArt.Music.resolve(key).key)
        }
        assertEquals("Core", PageArt.Charging.resolve(null).key)
        assertEquals("Vinyl", PageArt.Music.resolve(null).key)
    }
}
