# Release Notes

## v2.0.0

- Keep charging intel visible while locked and plugged in with the new optional switch under Display → Charging page. After browsing another page, the display timeout returns to Charging.
- AOD brightness follows the phone by default. Choose a manual level from 1% to 100% under Display without changing system brightness.

- Swipe on the AOD between the clock with charging information, the music player, the notification stack and the charging page. The old page icons at the bottom of the AOD are gone — swiping is the only page switch.
- New setting under Display → Music page: "Music first when playing" opens the music page instead of the clock when a wake gesture happens while music is playing.
- Choose from four animated music styles under Display.
- Show animated incoming notifications with message content hidden by default.
- Answer or decline supported incoming calls from the AOD after granting access.

- Play the HK AOD Lottie intro on each fresh launch.
- Use Material 3 navigation for Home, Display, Motion and About.
- Add a developer profile under About → About me.
- Detect lift by tracking tilt and shake by counting horizontal reversals. Both use the accelerometer.
- Restore wave-to-wake using the proximity sensor. Single-tap wake remains off.
- Global pocket detection: a sustained 800 ms proximity cover hides the AOD, ignores wake gestures and notification/call takeovers, and locks a locked screen; taking the phone out wakes the AOD again. Position settings now cover every AOD screen (clock, music, notifications, charging, incoming notification and incoming call).
- Dismissing an incoming-notification preview or a declined/missed call screen now turns the display off instead of returning to the clock or music page ("View stack" still opens the notification list). Charging-only always-on returns to Charging after a preview.
- New "Alert preview time" setting (Display → Notifications page) adjusts how long an incoming-notification preview stays on screen, from 2 to 30 seconds.
- New app icon: red eclipse ring with the HKAOD wordmark on black.
- The Charging page opens first while plugged in. Choose Power Core, Cells, Circuit or Wireless under Display → Charging page. These four new animations have their own picker and leave the music setting unchanged.
- Wave and pocket detection share the proximity sensor. HK AOD now measures cover time with a monotonic clock and handles 800–999 ms releases when both features are enabled.
- Show the actual accessibility service connection and instructions for reconnecting.
- Add automatic calibration for lift and shake thresholds, with a reset option.

## v1.0.0 — Initial Release

**First public release of HK AOD — a gesture-based Always-On Display for Android.**

### ✨ New Features

#### Always-On Display
- AOD overlay with clock, date, battery level and charging info
- Multiple clock styles, custom fonts and adjustable clock size
- 12/24 hour time format toggle
- Ambient toggles for notifications, media info, media controls, charging speed, notification intel and call intel

#### Wake Gestures
- **Lift to Wake** — detects a pick-up via accelerometer magnitude deviation after a confirmed rest period
- **Shake to Wake** — rapid oscillation detection with 5-level adjustable sensitivity
- **Wave to Wake** — wave or pass your hand over the proximity sensor
- **Pocket Detection** — locks the device after a sustained cover (≥800 ms), wakes when removed

#### Media Controls
- Play / pause / previous / next controls on the AOD
- Volume slider with long-press-and-drag swipe gesture
- Adjustable **Volume Swipe Steps** (1–5) for one-handed precision

#### Onboarding & Permissions
- Guided permission flow (accessibility service, notification access, overlay, battery optimization, notifications)
- Foreground keep-alive service for reliable sensing while the screen is off

### 🔧 Improvements
- Magnitude-based gesture detection that is orientation-independent (works in any device orientation)
- Debounced pocket detection to prevent false locks from brief hand passes
- Wave and pocket detection coexist without conflicting
- Wake gestures keep the AOD overlay visible, showing the clock and notifications

### 📦 Technical Details
- **Min SDK:** Android 10 (API 29)
- **Target SDK:** Android 15 (API 35)
- **Stack:** Kotlin, Jetpack Compose (Material 3), Navigation Compose, Lottie, Shizuku
- **Architecture:** Accessibility Service + Notification Listener + Foreground Service

### ⚠️ Known Limitations
- Gesture sensing relies on the device's accelerometer and proximity sensor
- Enable only the gestures you use to maximize battery life
