<div align="center">

# HK AOD

**Always-On Display with gesture-based wake for Android**

A lightweight Always-On Display (AOD) app built with Jetpack Compose that shows the clock, notifications, media controls and charging info over the lock screen — and wakes when you lift, shake or wave over your phone.

</div>

---

## What’s new in HK AOD 2.0

| To do this | Open |
|---|---|
| Keep charging details visible only while plugged in | **Display → Charging page → Always on for charging intel** |
| Choose Power Core, Cells, Circuit or Wireless | **Display → Charging page → Charging animation** |
| Follow device brightness or set a manual level | **Display → AOD brightness** |
| Move, resize or hide items on six AOD layouts | **Display → AOD page layout** |
| Set a 2–30 second notification preview | **Display → Notifications page → Alert preview time** |
| Use wave-to-wake with pocket detection | **Motion → Wake gestures** and **Motion → Pocket** |

## ✨ Features

### Always-On Display
- Clean, customizable AOD screen with clock, date and battery info
- Multiple **clock styles**, **fonts** and **sizes**
- 12 / 24 hour format toggle
- Shows **notifications**, **media info**, **charging speed** and more

### Swipeable AOD pages
Swipe left or right on the lock-screen display to switch pages. While plugged in, the AOD opens on Charging. When unplugged, it opens on Clock unless music is playing and **Music first when playing** is enabled under Display → Music page.

1. **Clock** shows the time, date, battery level and charging estimates.
2. **Music** follows the current Android media session. Choose Vinyl, Spectrum, Orbit or Cassette under Display → Music page. The animation pauses with playback.
3. **Notifications** shows a scrollable stack of active alerts, newest first. Grant notification access for this page and the player.
4. **Charging** shows the battery level, charging rate, status and estimated time to full. Under **Display → Charging page**, preview Power Core, Cells, Circuit or Wireless. These animations play while the page is visible and the charger is connected. Earlier selections from the music collection default to Power Core.

Use **Display → AOD page layout** to move, resize or hide elements on any of these four pages, the notification preview or the incoming call screen.

### Charging-only always-on display
Enable **Display → Charging page → Always on for charging intel** to keep the charging animation and battery details visible while the phone is locked and plugged in. This works with the Home screen’s **Always-on display** switch off. Swipe to browse the other pages. After the display timeout, HK AOD returns to Charging. Double-tap to reach the lock screen. Unplugging restores the normal display timeout or the global always-on setting. The charging option starts off.

### AOD brightness
**Display → AOD brightness → Use device brightness** is on by default. HK AOD follows the phone’s current setting, including adaptive brightness. Turn it off and select 1–100% for the AOD window only. The manual slider starts at 20% and remembers the last value. The phone’s system brightness setting stays unchanged.

### Incoming alerts and calls
Eligible alerts show an animated preview while the display is asleep or the AOD is visible. The default preview lasts six seconds.

- **Close**, a horizontal swipe or the preview timeout turns the screen off. When charging-only always-on is active, the preview returns to Charging.
- **View stack** opens Notifications, even while the charger is connected.
- **Display → Notifications page → Show notification content** starts off. Android privacy settings can further limit what appears. Quiet updates and ongoing notifications do not wake the display.

The incoming call screen takes priority. Enable **Phone state** and **Call controls** in App access for call detection and the Answer and Decline buttons. **Use phone app** returns to the system dialer. Call waiting and calls while unlocked stay in the phone app.

### Wake Gestures
- **Lift to Wake** — pick up the phone to show the AOD
- **Shake to Wake** — quickly shake left, right and left again in portrait orientation
- **Wave to Wake** — with the display asleep, briefly cover and uncover the proximity sensor near the top of the phone
- **Pocket Detection** — covering the sensor for 800 ms hides the AOD and blocks wake gestures and alerts until you uncover it
- **Auto-calibration** — measure resting gravity and accelerometer noise to tune lift and shake

### Media Controls
- Play / pause / skip controls on the AOD
- **Volume slider** with long-press swipe gesture
- Adjustable **volume swipe steps** for one-handed fine-tuning

### Customization
- Per-feature toggles and sensitivity sliders
- Ambient display toggles for notifications, media, charging and call info
- Independent app and AOD typography under **Display → Global typography**

---

## 📱 How It Works

The app uses an **Accessibility Service** to draw an AOD overlay on top of the lock screen, an accelerometer for lift and shake, and a proximity sensor for wave.

| Gesture | Sensor | Detection |
|---------|--------|-----------|
| Lift | Accelerometer | Tilt from face up or upside down to a portrait viewing angle within 1.5 seconds |
| Shake | Accelerometer | Two horizontal direction changes in 500 ms, with gravity filtered out |
| Wave | Proximity | Cover and uncover the sensor in 30–900 ms |

Wave and pocket detection share one sensor subscription. With both enabled, releasing a cover of 800 ms or longer wakes the AOD once. With pocket detection alone, the cover must last at least one second.

In gesture mode the display turns off after the selected timeout. With charging-only always-on active, the same timer returns other pages to Charging.

---

## 🛠 Tech Stack

- **Kotlin** + **Jetpack Compose** (Material 3)
- **Accessibility Service** — AOD overlay rendering
- **Notification Listener Service** — notification data for the AOD
- **Foreground Service** — keeps the app alive for gesture sensing
- **Navigation Compose**, **Lottie**, **Shizuku**, **Material Icons Extended**

---

## 🚀 Getting Started

### Requirements
- Android 10 (API 29) or higher
- An accelerometer for lift and shake gestures and a proximity sensor for wave. Each sensor works independently.

### Build and check a release

Use JDK 17 and Android SDK 35. Run the unit tests, Android lint and release build together.

```bash
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

With local signing configured in `signing/key.properties`, Gradle writes the signed APK to `app/build/outputs/apk/release/app-release.apk`. Without signing credentials, the release is unsigned. Keep keystores and signing credentials out of version control.

### Setup
The Lottie intro runs on each fresh launch. The first launch also opens **App access**. Use the settings icon to return to it later.

1. Enable the HKAOD accessibility service to show the display over the lock screen.
2. Choose optional access for call detection, notifications, media and battery optimization.
3. Choose wake gestures under **Motion**, enable **Always-on display** on Home, or enable just **Always on for charging intel** under **Display → Charging page**.
4. Open **Display** to set brightness, choose a clock, arrange the pages and set the timeout.
5. Lock the phone to try the selected gestures. Double-tap the visible overlay to dismiss it.

If HK AOD reports that the service is disconnected after clearing app data, open **App access → Accessibility service**. Turn HKAOD off and back on, then check that the app reports a connection.

### Calibrate motion
Place the phone on a steady surface and select **Motion → Calibrate automatically**. Leave it still for four seconds. The app allows one second to settle, then measures gravity and accelerometer noise for three seconds. It saves the thresholds locally for the detected sensor. An interrupted or unstable measurement leaves previous settings intact.

Shake sensitivity adjusts the measured shake threshold. Use **Reset calibration** to restore the default thresholds. The service loads changes when the display switches off.

---

## 🗂 Project Structure

```
app/src/main/java/com/hktamizhan/hkaod/
├── MainActivity.kt           # Material 3 dashboard and navigation
├── Setup.kt                  # First-run setup and app access
├── Motion.kt                 # Calibration and gesture detection
├── MotionSettings.kt         # Accelerometer sampling and preferences
├── DisplaySettings.kt        # Clock, page, brightness and animation controls
├── AodDisplayPolicy.kt       # Brightness, charging wake and timeout rules
├── PositionSettings.kt       # Interactive layout preview
├── DevProfileScreen.kt       # About and developer profile
├── SplashActivity.kt         # App launcher splash
├── AODService.kt             # Accessibility service, sensors, overlay & wake logic
├── AODScreen.kt              # Clock, media controls and display state
├── AodPages.kt               # Swipeable AOD, incoming alerts and calls
├── AodNotifications.kt       # Notification listener and privacy filters
├── AlertState.kt             # Notification ordering and alert timing
├── AODActivity.kt            # Full-screen AOD activity (alternative view)
└── AODKeepAliveService.kt    # Foreground service to keep sensing alive
```

---

## ⚠️ Notes

- Wake gestures are disabled while a call is in progress
- The service stops accelerometer sampling when lift and shake are both off

---

## 📄 License

This project is for personal/educational use. See the source files for details.

---

Made with ❤️ by **HK Tamizhan**
