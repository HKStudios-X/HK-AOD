package com.hktamizhan.hkaod

import org.junit.Assert.*
import org.junit.Test

class AodDisplayPolicyTest {
    @Test fun deviceBrightnessIgnoresLastManualLevel() {
        for (level in listOf(-1, 1, 20, 100, 200)) {
            assertEquals(-1f, aodBrightness(true, level), 0f)
        }
    }

    @Test fun manualBrightnessStaysVisibleAndClampsInvalidValues() {
        assertEquals(0.01f, aodBrightness(false, -10), 0f)
        assertEquals(0.01f, aodBrightness(false, 1), 0f)
        assertEquals(0.20f, aodBrightness(false, DEFAULT_BRIGHTNESS_PERCENT), 0f)
        assertEquals(0.75f, aodBrightness(false, 75), 0f)
        assertEquals(1f, aodBrightness(false, 120), 0f)
    }

    @Test fun chargingWakeRequiresLockedUnobstructedIdlePhone() {
        assertTrue(allowChargingWake(true, true, false, false, false))
        assertFalse(allowChargingWake(false, true, false, false, false))
        assertFalse(allowChargingWake(true, false, false, false, false))
        assertFalse(allowChargingWake(true, true, true, false, false))
        assertFalse(allowChargingWake(true, true, false, true, false))
        assertFalse(allowChargingWake(true, true, false, false, true))
    }

    @Test fun onlyChargingPageStaysOnAfterChargingTimeout() {
        for (alwaysOn in listOf(false, true)) {
            for (page in 0..2) {
                assertEquals(IdleAction.RETURN_TO_CHARGING, idleAction(true, alwaysOn, true, page))
            }
            assertEquals(IdleAction.STAY, idleAction(true, alwaysOn, true, CHARGING_PAGE))
        }
    }

    @Test fun unpluggingRestoresNormalTimeoutOrGlobalAlwaysOn() {
        for (page in 0..3) {
            assertEquals(IdleAction.SCREEN_OFF, idleAction(true, false, false, page))
            assertEquals(IdleAction.STAY, idleAction(true, true, false, page))
        }
    }

    @Test fun sleepingDisplayDoesNotRunAnIdleTimer() {
        for (page in 0..3) {
            assertEquals(IdleAction.STAY, idleAction(false, false, true, page))
            assertEquals(IdleAction.STAY, idleAction(false, false, false, page))
        }
    }
}
