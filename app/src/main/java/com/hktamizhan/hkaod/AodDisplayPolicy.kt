package com.hktamizhan.hkaod

import android.content.SharedPreferences
import android.view.WindowManager

internal const val CHARGING_PAGE = 3
// Use a fresh key so an old experimental setting cannot silently wake the phone.
internal const val KEEP_CHARGING_PAGE = "keep_charging_page_on"
internal const val DEVICE_BRIGHTNESS = "aod_device_brightness"
internal const val MANUAL_BRIGHTNESS = "aod_brightness_percent"
internal const val DEFAULT_BRIGHTNESS_PERCENT = 20

internal fun aodBrightness(deviceDefault: Boolean, percent: Int): Float =
    if (deviceDefault) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    else percent.coerceIn(1, 100) / 100f

internal fun SharedPreferences.aodBrightness() = aodBrightness(
    getBoolean(DEVICE_BRIGHTNESS, true),
    getInt(MANUAL_BRIGHTNESS, DEFAULT_BRIGHTNESS_PERCENT)
)

internal fun SharedPreferences.keepChargingPage(plugged: Boolean) =
    plugged && getBoolean(KEEP_CHARGING_PAGE, false)

internal fun allowChargingWake(
    enabledAndPlugged: Boolean, locked: Boolean, pocketed: Boolean,
    inCall: Boolean, previewing: Boolean
) = enabledAndPlugged && locked && !pocketed && !inCall && !previewing

internal enum class IdleAction { STAY, RETURN_TO_CHARGING, SCREEN_OFF }

internal fun idleAction(
    displayOn: Boolean, alwaysOn: Boolean, keepCharging: Boolean, page: Int
): IdleAction = when {
    !displayOn -> IdleAction.STAY
    keepCharging && page != CHARGING_PAGE -> IdleAction.RETURN_TO_CHARGING
    keepCharging || alwaysOn -> IdleAction.STAY
    else -> IdleAction.SCREEN_OFF
}
