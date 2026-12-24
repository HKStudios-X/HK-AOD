package com.hktamizhan.hkaod

import org.junit.Assert.*
import org.junit.Test

class AODPositionsTest {
    @Test fun slowDragsCanLeaveAndReenterTheCenterGuide() {
        val axis = DragAxis(0.5f, 200)
        repeat(4) { assertEquals(0.5f, axis.move(2f)) }
        assertEquals(0.56f, axis.move(4f), 0.0001f)
        assertFalse(axis.snapped)
        assertEquals(0.5f, axis.move(-5f))
        assertTrue(axis.snapped)
        assertEquals(0f, axis.move(-500f))
        assertEquals(1f, axis.move(500f))
    }

    @Test fun pagesCoverEveryAodScreen() {
        assertEquals(
            listOf("clock", "music", "notifications", "incoming_notification", "incoming_call", "charging_page"),
            AODPositions.Pages.map { it.id }
        )
        assertEquals(
            listOf("music_heading", "music_art", "music_title", "music_artist", "music_controls"),
            AODPositions.elementsForPage("music")
        )
        assertEquals(
            listOf("notif_heading", "notif_list"),
            AODPositions.elementsForPage("notifications")
        )
        assertEquals(
            listOf("alert_heading", "alert_art", "alert_card", "alert_actions"),
            AODPositions.elementsForPage("incoming_notification")
        )
        assertEquals(
            listOf("call_heading", "call_art", "call_controls"),
            AODPositions.elementsForPage("incoming_call")
        )
        assertEquals(
            listOf("charge_heading", "charge_art", "charge_intel"),
            AODPositions.elementsForPage("charging_page")
        )
    }

    @Test fun everyElementHasDefaultLabelAndUniqueKey() {
        assertEquals(AODPositions.AllElements.distinct(), AODPositions.AllElements)
        for (element in AODPositions.AllElements) {
            assertNotNull("missing default for $element", AODPositions.Defaults[element])
            assertNotEquals(element, AODPositions.labelFor(element))
            // Stored keys are "${element}_pos_x" etc.; new pages must not
            // reuse the legacy clock keys.
            if (element !in AODPositions.Elements) {
                assertFalse(element in listOf("clock", "date", "charging"))
            }
        }
        assertEquals(AODPositions.Elements, AODPositions.elementsForPage("unknown"))
    }

    @Test fun legacyClockDefaultsUnchanged() {
        assertEquals(listOf("clock", "date", "charging"), AODPositions.Elements)
        assertEquals(AODPosition(0.5f, 0.35f, 1f, true, "center"), AODPositions.Defaults.getValue("clock"))
        assertEquals(AODPosition(0.5f, 0.46f, 1f, true, "center"), AODPositions.Defaults.getValue("date"))
        assertEquals(AODPosition(0.5f, 0.72f, 1f, true, "center"), AODPositions.Defaults.getValue("charging"))
    }

    @Test fun normalizationClampsAndValidatesAlign() {
        val result = AODPositions.normalized(AODPosition(-1f, 2f, 10f, false, "bogus"))
        assertEquals(AODPosition(0f, 1f, 2.5f, false, "center"), result)
        val valid = AODPosition(0.25f, 0.75f, 0.5f, true, "end")
        assertEquals(valid, AODPositions.normalized(valid))
    }
}
