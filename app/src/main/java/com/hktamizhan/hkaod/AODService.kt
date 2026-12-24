package com.hktamizhan.hkaod

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.Manifest
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class AODService : AccessibilityService(), SensorEventListener {

    // ─── Companion ───────────────────────────────────────────────
    companion object {
        private var instance: AODService? = null
        fun getService(): AODService? = instance
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected

        private val _incomingCall = MutableStateFlow(false)
        val incomingCall: StateFlow<Boolean> = _incomingCall
        val callState = MutableStateFlow(android.telephony.TelephonyManager.CALL_STATE_IDLE)

        // Timestamp of the last call that rang but was never answered.
        // Used by "Call Intel" on the AOD to show a "Missed call" line.
        val missedCallAt = MutableStateFlow(0L)

        // Charger state for the AOD charging page / landing logic. Updated
        // by the battery receiver and seeded from the sticky broadcast.
        private val _pluggedIn = MutableStateFlow(false)
        val pluggedIn: StateFlow<Boolean> = _pluggedIn
    }

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var proximity: Sensor? = null
    private var detector: MotionDetector? = null
    private var waveDetector: WaveDetector? = null

    // Pocket detection. The detector (and its pocketed state) deliberately
    // survives stopSensors()/screen transitions: the phone stays covered
    // while the screen turns on/off, and the eventual release must still
    // register. Only the gesture detectors are recreated per screen-off.
    private var pocketDetector: PocketDetector? = null
    private var pocketConfirmRunnable: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var accelSubscribed = false
    private var proxSubscribed = false

    // Non-wake-up accelerometers stop delivering samples when the CPU suspends.
    private var cpuWakeLock: PowerManager.WakeLock? = null

    // Samsung's own AOD runs as a "dream": on screen timeout DREAMING_STARTED
    // fires first and SCREEN_OFF only ~1–1.5 s later. A gesture inside that
    // gap wakes the screen, then the late SCREEN_OFF used to tear the new AOD
    // down (screen blinked → plain lock screen). Remember when a gesture woke
    // the screen so that late SCREEN_OFF can be recognised and undone once.
    private var lastGestureWakeAt = 0L

    // ─── Telephony ───────────────────────────────────────────────
    private var telephonyManager:   android.telephony.TelephonyManager? = null
    private var phoneStateListener: android.telephony.PhoneStateListener? = null
    private var wasRinging = false

    // ─── Overlay ─────────────────────────────────────────────────
    private var overlayView:           android.view.View? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null

    // Wait out Samsung's dream-to-screen-off transition and allow the first
    // proximity sample to arrive. Never wake a phone in use or in a pocket.
    private fun chargingAllowed() = allowChargingWake(
        settings().keepChargingPage(pluggedIn.value), isKeyguardLocked(), pocketedNow(),
        isInCall() || _incomingCall.value, AodNotifications.state.value.arrival != null
    )

    private val chargingWake = Runnable {
        if (instance !== this || !chargingAllowed()) return@Runnable
        if (!isDisplayInteractive()) acquireDisplayWake()
        startAODOverlay()
    }

    private fun scheduleChargingPage() {
        mainHandler.removeCallbacks(chargingWake)
        if (settings().keepChargingPage(pluggedIn.value)) {
            mainHandler.postDelayed(chargingWake, 1000L)
        }
    }

    private var displayInteractive  = true     // kept in sync with screen broadcasts

    // ─── Screen State Receiver ────────────────────────────────────
    // SCREEN_OFF → start AOD overlay + register sensors (if any trigger enabled)
    // SCREEN_ON  → stop gesture detection
    // USER_PRESENT (unlocked) → remove overlay, stop sensors
    // DREAMING_STARTED/STOPPED → handle "Stay awake" charging dimmed state
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {

                Intent.ACTION_SCREEN_OFF -> {
                    Log.d("HKAOD", "── SCREEN OFF ──")
                    displayInteractive = false
                    scheduleChargingPage()
                    val sinceGesture = SystemClock.elapsedRealtime() - lastGestureWakeAt
                    if (lastGestureWakeAt > 0L && sinceGesture < 3_000L) {
                        // Late SCREEN_OFF racing a gesture wake (see
                        // lastGestureWakeAt) — keep the AOD and wake once more.
                        Log.d("HKAOD", "SCREEN OFF ${sinceGesture}ms after gesture wake — re-waking AOD")
                        lastGestureWakeAt = 0L
                        registerSensors()
                        acquireDisplayWake()
                        startAODOverlay(force = true)
                    } else {
                        lastGestureWakeAt = 0L
                        checkAndStartAODLogic()
                    }
                    updateCpuWakeLock()
                }

                Intent.ACTION_DREAMING_STARTED -> {
                    // Device entered daydream mode (e.g., "Stay awake" while charging).
                    // Treat this like screen-off for AOD purposes: show overlay, register sensors.
                    Log.d("HKAOD", "── DREAMING STARTED ──")
                    displayInteractive = false
                    checkAndStartAODLogic()
                    updateCpuWakeLock()
                }

                Intent.ACTION_DREAMING_STOPPED -> {
                    // A dream can end by going fully to sleep. Keep listening in that case.
                    displayInteractive = isDisplayInteractive()
                    if (displayInteractive) {
                        stopSensors()
                        if (!isInCall() && settings().getBoolean("ambient_enabled", false)) startAODOverlay()
                        startPocketMonitor()
                    } else {
                        checkAndStartAODLogic()
                        updateCpuWakeLock()
                    }
                }

                Intent.ACTION_SCREEN_ON -> {
                    // Display woke (power button or gesture).
                    // Always-On mode keeps its overlay alive — but only while
                    // the device is locked (startAODOverlay checks this), so
                    // devices without a secure lock screen never get the AOD
                    // drawn over the home screen.
                    Log.d("HKAOD", "── SCREEN ON ──")
                    displayInteractive = true
                    val prefs = getSharedPreferences("HKAOD_PREFS", MODE_PRIVATE)
                    if ((!isInCall() && prefs.getBoolean("ambient_enabled", false)) || chargingAllowed()) {
                        startAODOverlay()
                    }
                    stopSensors()
                    // Global pocket detection keeps watching while the AOD is
                    // up on a locked screen (startPocketMonitor itself refuses
                    // to run while unlocked/in use).
                    startPocketMonitor()
                }

                Intent.ACTION_USER_PRESENT -> {
                    // Device fully unlocked — remove AOD
                    mainHandler.removeCallbacks(chargingWake)
                    Log.d("HKAOD", "── USER PRESENT — removing AOD ──")
                    lastGestureWakeAt = 0L
                    _incomingCall.value = false
                    AodNotifications.dismiss()
                    pocketDetector = null
                    displayInteractive = true
                    removeAODOverlay()
                    stopSensors()
                }
            }
        }
    }

    // ─── Battery drain learning (time-remaining estimate) ────────
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
            val plugged = intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) > 0
            if (pluggedIn.value != plugged) {
                _pluggedIn.value = plugged
                // A connection change can arrive with the overlay already open.
                // Only the power transition may start it, never a battery-level tick.
                overlayView?.keepScreenOn = settings().keepChargingPage(plugged)
                scheduleChargingPage()
            }
            if (level < 0 || scale <= 0) return
            BatteryDrainTracker.onBatteryChanged(context, level * 100 / scale, plugged)
        }
    }

    // ─── CPU wake lock for accelerometer gestures ────────────────
    private fun updateCpuWakeLock() {
        val pocketListening = pocketEnabled() && proxSubscribed
        val want = !displayInteractive && (
            (detector != null && accelerometer?.isWakeUpSensor == false) ||
            ((waveDetector != null || pocketListening) && proximity?.isWakeUpSensor == false)
        )
        val held = cpuWakeLock?.isHeld == true
        if (want && !held) {
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = cpuWakeLock ?: pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "hkaod:gestures"
                ).also { it.setReferenceCounted(false); cpuWakeLock = it }
                // Safety cap; renewed on the next screen-off.
                wl.acquire(4 * 60 * 60 * 1000L)
                Log.d("HKAOD", "CPU wake lock acquired for non-wake-up sensors")
            } catch (e: Exception) {
                Log.w("HKAOD", "CPU wake lock failed: ${e.message}")
            }
        } else if (!want && held) {
            try { cpuWakeLock?.release() } catch (_: Exception) {}
            Log.d("HKAOD", "CPU wake lock released")
        }
    }

    // ─── Lock state ──────────────────────────────────────────────
    private fun isKeyguardLocked(): Boolean = try {
        (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
    } catch (_: Exception) { true }

    private fun isDisplayInteractive(): Boolean = try {
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    } catch (_: Exception) { true }

    // The AOD may only appear while the display is off or the lock screen is
    // up. Once the user has unlocked and is using the phone it must never
    // show (that was the "AOD pops up randomly while unlocked" bug — a lift,
    // shake or Always-On screen-on could draw it over any app).
    private fun canShowAOD(): Boolean = !isDisplayInteractive() || isKeyguardLocked()

    // ─── Wake Screen ─────────────────────────────────────────────
    // Sensors call this when they detect a gesture.
    // Wakes the display so the AOD overlay becomes clearly visible.
    // The overlay is NOT removed here — it stays so the user sees the
    // AOD (clock, notifications). Double-tap on the AOD dismisses the
    // overlay to reveal the lock screen; the screen timeout turns the
    // display off and the next SCREEN_OFF cycle restarts the AOD.
    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        // Never wake into the AOD while the phone is unlocked and in use.
        // Decided before the wake lock, because once the display is on the
        // keyguard may still be unlocked during the lock-delay grace period.
        if (!canShowAOD()) {
            Log.d("HKAOD", "wakeScreen ignored — device unlocked and in use")
            return
        }
        if (pocketedNow()) {
            Log.d("HKAOD", "wakeScreen ignored — phone pocketed")
            return
        }
        // Gestures are glance gestures: they only act while the display is
        // off (or in Samsung's AOD dream). With the lock screen already on,
        // picking the phone up to unlock must not throw the AOD over it.
        if (displayInteractive) {
            Log.d("HKAOD", "wakeScreen ignored — display already on")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (lastGestureWakeAt > 0 && now - lastGestureWakeAt < 1000L) return
        lastGestureWakeAt = now
        acquireDisplayWake()
        // A gesture must always reveal the AOD, even if the overlay timed out
        // earlier. startAODOverlay() no-ops when the overlay is already up.
        startAODOverlay(force = true)
    }

    @Suppress("DEPRECATION")
    private fun acquireDisplayWake() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "hkaod:sensorwake"
            )
            // Acquire with an overall safety timeout, and release the moment the
            // display has been brought up. `isHeld` matters: release() on a
            // wake lock that the timeout already released throws
            // "WakeLock under-locked" and would crash the service.
            wl.acquire(5_000L)
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    if (wl.isHeld) wl.release()
                } catch (e: Exception) {
                    Log.w("HKAOD", "WakeLock release failed: ${e.message}")
                }
            }, 2_000L)
            Log.d("HKAOD", "Display woken via WakeLock — AOD overlay kept visible")
        } catch (e: Exception) {
            Log.e("HKAOD", "WakeLock failed: ${e.message}")
        }
    }

    // ─── Lifecycle ────────────────────────────────────────────────
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance             = this
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        proximity = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)

        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE)
                as android.telephony.TelephonyManager

        phoneStateListener = object : android.telephony.PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                val previous = callState.value
                if (state == previous) return
                callState.value = state
                when (state) {
                    TelephonyManager.CALL_STATE_RINGING -> {
                        wasRinging = true
                        lastGestureWakeAt = 0L
                        AodNotifications.dismiss()
                        stopSensors()
                        // Leave call waiting and calls while unlocked to the native dialer.
                        _incomingCall.value = previous != TelephonyManager.CALL_STATE_OFFHOOK &&
                            settings().getBoolean("ambient_call_intel", true) && canShowAOD()
                        if (_incomingCall.value) {
                            if (!isDisplayInteractive() && !pocketedNow()) acquireDisplayWake()
                            startAODOverlay(force = true)
                        } else removeAODOverlay()
                    }
                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        wasRinging = false
                        _incomingCall.value = false
                        removeAODOverlay()
                        stopSensors()
                    }
                    TelephonyManager.CALL_STATE_IDLE -> {
                        val showingCallAod = _incomingCall.value
                        if (wasRinging) missedCallAt.value = System.currentTimeMillis()
                        wasRinging = false
                        _incomingCall.value = false
                        removeAODOverlay()
                        if (showingCallAod) {
                            // The call AOD screen was up: dismiss to display
                            // off instead of falling back to the clock page.
                            // lockDevice() triggers the SCREEN_OFF cycle that
                            // restarts sensors when the display is off.
                            if (isDisplayInteractive() && isKeyguardLocked()) lockDevice()
                        } else if (!displayInteractive) {
                            checkAndStartAODLogic()
                            updateCpuWakeLock()
                        }
                    }
                }
            }
        }

        listenForCalls()

        // ✅ Register SCREEN_ON, SCREEN_OFF, USER_PRESENT, and dreaming (daydream)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DREAMING_STARTED)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        }
        registerReceiver(screenStateReceiver, filter)
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.let { _pluggedIn.value = it.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) > 0 }
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes   = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags        = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }

        AODKeepAliveService.start(this)

        // The service can restart while the display is already off (app
        // update, accessibility reconnect, reboot). Without this, gestures
        // would stay dead until the next screen-off broadcast.
        displayInteractive = isDisplayInteractive()
        if (displayInteractive) {
            startPocketMonitor()
        } else {
            checkAndStartAODLogic()
            updateCpuWakeLock()
        }
        scheduleChargingPage()
        _connected.value = true
        Log.d("HKAOD", "Accessibility service connected")
    }

    internal fun listenForCalls() {
        // Registering for call state needs READ_PHONE_STATE. If the user hasn't
        // granted it yet, listen() throws SecurityException — guard so the
        // accessibility service doesn't crash on connect.
        try {
            @Suppress("DEPRECATION")
            telephonyManager?.listen(
                phoneStateListener,
                android.telephony.PhoneStateListener.LISTEN_CALL_STATE
            )
        } catch (e: SecurityException) {
            Log.w("HKAOD", "Cannot listen to call state — READ_PHONE_STATE not granted")
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        mainHandler.removeCallbacks(chargingWake)
        _connected.value = false
        stopSensors()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(chargingWake)
        _connected.value = false
        _incomingCall.value = false
        callState.value = TelephonyManager.CALL_STATE_IDLE
        super.onDestroy()
        removeAODOverlay()
        @Suppress("DEPRECATION")
        telephonyManager?.listen(phoneStateListener, android.telephony.PhoneStateListener.LISTEN_NONE)
        AODKeepAliveService.stop(this)
        stopSensors()
        try { if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release() } catch (_: Exception) {}
        try { unregisterReceiver(screenStateReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    fun lockDevice() {
        // A deliberate screen-off must never trigger the Samsung late-broadcast retry.
        lastGestureWakeAt = 0L
        Log.d("HKAOD", "lockDevice → accessibility GLOBAL_ACTION_LOCK_SCREEN")
        performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    }

    // Called when a gesture-woken AOD times out. Removes the overlay and,
    // while still on the lock screen, turns the display back off — so a
    // glance gesture ends with the screen off instead of a bright lock screen.
    // Never locks a phone that is unlocked (lock-delay grace period).
    fun onAODTimeout() {
        if (isInCall() || _incomingCall.value || settings().keepChargingPage(pluggedIn.value)) return
        removeAODOverlay()
        if (isDisplayInteractive() && isKeyguardLocked()) {
            Log.d("HKAOD", "AOD timeout → screen off")
            lockDevice()
        }
    }

    // Notification/call AOD screens never fall back to the clock or music
    // page on dismissal: the overlay comes down and the display turns off
    // (a locked screen locks; the SCREEN_OFF cycle restarts sensing).
    internal fun dismissAlertToScreenOff() {
        // An alert already cleared by the UI can return directly to the
        // persistent charging page, without a power-off / wake flicker.
        if (chargingAllowed() && overlayView != null) return
        removeAODOverlay()
        if (isDisplayInteractive() && isKeyguardLocked() && !isInCall()) {
            Log.d("HKAOD", "Alert dismissed — turning display off")
            lockDevice()
        }
    }

    internal fun canShowArrival(): Boolean =
        !_incomingCall.value && !isInCall() && canShowAOD() && !pocketedNow() &&
            (overlayView != null || !isDisplayInteractive())

    internal fun showArrival() {
        if (!canShowArrival()) {
            AodNotifications.dismiss()
            return
        }
        if (!isDisplayInteractive()) {
            lastGestureWakeAt = SystemClock.elapsedRealtime()
            acquireDisplayWake()
        }
        startAODOverlay(force = true)
    }

    // The native phone UI remains underneath the overlay and handles unsupported calls.
    internal fun usePhoneApp() {
        _incomingCall.value = false
        removeAODOverlay()
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        try {
            getSystemService(TelecomManager::class.java)?.showInCallScreen(false)
        } catch (_: SecurityException) {
            // The default dialer remains available after removing the overlay.
        }
    }

    @Suppress("DEPRECATION")
    internal fun respondToCall(answer: Boolean) {
        if (!_incomingCall.value || callState.value != TelephonyManager.CALL_STATE_RINGING) return
        val telecom = getSystemService(TelecomManager::class.java)
        if (telecom == null ||
            checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
        ) {
            usePhoneApp()
            return
        }
        var declined = false
        runCatching {
            if (telephonyManager?.callState != TelephonyManager.CALL_STATE_RINGING) return@runCatching
            if (answer) telecom.acceptRingingCall(VideoProfile.STATE_AUDIO_ONLY)
            else if (telecom.endCall()) {
                wasRinging = false
                declined = true
            }
        }
        // Declining dismisses the call AOD straight to display off;
        // answering hands over to the in-call screen as before.
        if (declined) dismissAlertToScreenOff() else usePhoneApp()
    }

    private fun isInCall(): Boolean {
        if (callState.value != TelephonyManager.CALL_STATE_IDLE) return true
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            telephonyManager?.callState?.let { it != TelephonyManager.CALL_STATE_IDLE } ?: false
        } catch (_: SecurityException) { false }
    }

    // ─── AOD Logic ────────────────────────────────────────────────
    // On screen off:
    // 1. Always-On mode → keep the AOD overlay alive for the whole
    //    screen-off period. Otherwise no overlay is kept (a wake
    //    gesture creates it on demand — see wakeScreen()).
    // 2. Register sensors if any wake trigger is enabled
    //    → sensors call wakeScreen() which wakes the display and makes
    //       sure the AOD overlay is showing.
    private fun checkAndStartAODLogic() {
        if (isInCall()) {
            Log.d("HKAOD", "Call in progress — skipping AOD")
            return
        }

        val prefs          = getSharedPreferences("HKAOD_PREFS", MODE_PRIVATE)
        val isAlwaysOn     = prefs.getBoolean("ambient_enabled", false)
        if (isAlwaysOn) {
            // Always-On mode: keep the overlay alive for the whole screen-off
            // period so it is already visible whenever the display wakes.
            startAODOverlay()
        } else {
            // Not always-on: don't leave a Compose overlay alive all night.
            // A wake gesture
            // re-creates it (see wakeScreen()).
            removeAODOverlay()
        }

        registerSensors()
    }

    // ─── Pocket detection ─────────────────────────────────────────
    // Global gate: while the proximity sensor stays covered (≥800 ms) the
    // phone is pocketed — every wake gesture, the AOD overlay and the
    // notification/call takeovers stay suppressed, and a locked screen locks
    // off. Taking the phone back out wakes the AOD again. It never runs
    // while unlocked/in use or during a call (proximity near the ear).
    private fun pocketEnabled(): Boolean =
        settings().getBoolean("pocket_detection_enabled", false)

    private fun pocketedNow(): Boolean = pocketEnabled() && pocketDetector?.pocketed == true

    private fun startPocketMonitor() {
        if (!pocketEnabled() || isInCall()) return
        if (displayInteractive && !isKeyguardLocked()) return
        listenForProximity(wave = false)
    }

    // Both detectors need the same on-change stream, including its first reading.
    private fun listenForProximity(wave: Boolean) {
        val sensor = proximity ?: return
        val pocket = pocketEnabled()
        if (!pocket && !wave) return
        if (!proxSubscribed) {
            if (!subscribe(sensor)) return
            proxSubscribed = true
        }
        if (pocket && pocketDetector == null) pocketDetector = PocketDetector(sensor.maximumRange)
        if (wave && waveDetector == null) waveDetector = WaveDetector(sensor.maximumRange)
        updateCpuWakeLock()
    }

    private fun armPocketTimer() {
        if (pocketConfirmRunnable != null) return
        val detector = pocketDetector ?: return
        val runnable = Runnable {
            pocketConfirmRunnable = null
            if (!pocketEnabled()) return@Runnable
            if (detector.checkTimeout(SystemClock.elapsedRealtime()) == PocketEvent.CONFIRMED) {
                onPocketConfirmed()
            }
        }
        pocketConfirmRunnable = runnable
        mainHandler.postDelayed(runnable, detector.remainingMs(SystemClock.elapsedRealtime()))
    }

    private fun cancelPocketTimer() {
        pocketConfirmRunnable?.let { mainHandler.removeCallbacks(it) }
        pocketConfirmRunnable = null
    }

    private fun onPocketConfirmed() {
        Log.d("HKAOD", "Pocket confirmed — hiding AOD, suppressing wake gestures")
        removeAODOverlay()
        // Only ever lock a locked phone; an unlocked/in-use phone is never
        // locked by pocket detection.
        if (displayInteractive && isKeyguardLocked() && !isInCall()) {
            Log.d("HKAOD", "Pocket confirmed on locked screen — locking device")
            lockDevice()
        }
    }

    private fun registerSensors() {
        if (displayInteractive) return
        val prefs = settings()
        val lift = prefs.getBoolean("lift_enabled", false)
        val shake = prefs.getBoolean("shake_enabled", false)
        val wave = prefs.getBoolean("wave_enabled", false)
        if ((lift || shake) && detector == null) {
            accelerometer?.let { sensor ->
                if (subscribe(sensor)) {
                    accelSubscribed = true
                    detector = MotionDetector(
                        loadCalibration(prefs, sensor) ?: MotionThresholds(),
                        lift, shake, prefs.getFloat("shake_enabled_sens", 3f)
                    )
                }
            }
        }
        listenForProximity(wave)
        Log.d("HKAOD", "Gestures lift=$lift shake=$shake wave=$wave pocket=${pocketEnabled()}, " +
            "listening accelerometer=${detector != null} proximity=$proxSubscribed waveReady=${waveDetector != null}")
    }

    private fun subscribe(sensor: Sensor): Boolean = try {
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI).also {
            if (!it) Log.w("HKAOD", "Unable to register ${sensor.name}")
        }
    } catch (error: SecurityException) {
        Log.w("HKAOD", "Sensor access denied for ${sensor.name}", error)
        false
    }

    private fun stopSensors() {
        cancelPocketTimer()
        if (detector == null && waveDetector == null && !accelSubscribed && !proxSubscribed) return
        sensorManager.unregisterListener(this)
        detector = null
        waveDetector = null
        accelSubscribed = false
        proxSubscribed = false
        // pocketDetector/pocketed intentionally survive (see field comment);
        // the confirmation timer is dropped so a stale near can't confirm.
        updateCpuWakeLock()
    }

    private fun handleProximity(distance: Float) {
        if (!proxSubscribed || !distance.isFinite() || distance < 0f) return
        // Samsung Ear Hover sometimes reports a zero or unrelated timestamp on
        // release. Use the same monotonic clock as the pocket timer for both edges.
        val now = SystemClock.elapsedRealtime()
        val pocket = pocketDetector?.takeIf { pocketEnabled() }
        val wave = waveDetector?.takeUnless { displayInteractive }
        val event = pocket?.detect(distance, now)
        if (pocket != null && pocket.covering && !pocket.pocketed) armPocketTimer()
        else cancelPocketTimer()

        // Always consume the far edge, even if a pocket release owns the wake.
        val gesture = wave?.detect(distance, now)
        Log.d("HKAOD", "Proximity distance=$distance waveReady=${wave != null} pocket=$event")
        when {
            event == PocketEvent.CONFIRMED -> onPocketConfirmed()
            event == PocketEvent.RELEASED -> {
                if (pocket.shouldWakeOnRelease(wave != null) && !isInCall()) {
                    Log.d("HKAOD", "Pocket released after ${pocket.lastCoverMs}ms — waking AOD")
                    wakeScreen()
                }
            }
            gesture == Gesture.WAVE -> {
                Log.d("HKAOD", "Wake gesture: $gesture")
                wakeScreen()
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values
        val now = event.timestamp / 1_000_000L
        when (event.sensor.type) {
            // Pocket monitoring can run while display is on (locked AOD), so
            // proximity is not gated on displayInteractive here; the gesture
            // detectors below stay screen-off only, as before.
            Sensor.TYPE_PROXIMITY -> handleProximity(values[0])
            Sensor.TYPE_ACCELEROMETER -> {
                if (displayInteractive) return
                val gesture = detector?.detect(values[0], values[1], values[2], now) ?: return
                Log.d("HKAOD", "Wake gesture: $gesture")
                wakeScreen()
            }
            else -> Unit
        }
    }

    // ─── Overlay Start ───────────────────────────────────────────
    // `force` is used only by wakeScreen(), which already checked
    // canShowAOD() before turning the display on.
    fun startAODOverlay(force: Boolean = false) {
        if (pocketedNow()) {
            Log.d("HKAOD", "startAODOverlay skipped — phone pocketed")
            return
        }
        if (!force && !canShowAOD()) {
            Log.d("HKAOD", "startAODOverlay skipped — device unlocked")
            return
        }
        Handler(Looper.getMainLooper()).post {
            if (overlayView != null) {
                Log.d("HKAOD", "Overlay already showing — skip")
                return@post
            }

            Log.d("HKAOD", "startAODOverlay — building overlay")

            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

            // ✅ Always use ACCESSIBILITY_OVERLAY — works on locked AND unlocked screen
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE          or
                        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED       or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN       or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS       or
                        WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity          = Gravity.TOP or Gravity.START

                screenBrightness = settings().aodBrightness()
                buttonBrightness = 0f
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }

            val lifecycleOwner = OverlayLifecycleOwner().also {
                it.onCreate()
                it.onStart()
                it.onResume()
            }
            overlayLifecycleOwner = lifecycleOwner

            // Persistent only when the dashboard's "Always On" mode is on.
            // Otherwise the overlay times out so it doesn't stay stuck.
            val prefs = getSharedPreferences("HKAOD_PREFS", MODE_PRIVATE)
            val isAlwaysOn = prefs.getBoolean("ambient_enabled", false)

            // In glance mode the AOD timer owns dismissal. The lock screen's
            // shorter idle timer otherwise cuts off alerts and mid-page swipes.
            if (!isAlwaysOn && !_incomingCall.value) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            }
            val composeView = ComposeView(this).apply {
                keepScreenOn = prefs.keepChargingPage(pluggedIn.value)
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                setContent {
                    AODOverlayScreen(
                        isAlwaysOn    = isAlwaysOn,
                        onDismiss     = {
                            mainHandler.removeCallbacks(chargingWake)
                            removeAODOverlay()
                        },
                        onTimeout     = { onAODTimeout() }
                    )
                }
            }

            overlayView = composeView

            try {
                wm.addView(composeView, params)
                // Hide the status/navigation bars for this overlay window so the
                // AOD really is a full-black screen (API 30+).
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    composeView.windowInsetsController?.hide(android.view.WindowInsets.Type.systemBars())
                }
                Log.d("HKAOD", "AOD Overlay addView SUCCESS brightness=${params.screenBrightness} chargingAlways=${composeView.keepScreenOn}")
            } catch (e: Exception) {
                Log.e("HKAOD", "addView FAILED: ${e.message}")
                overlayView           = null
                overlayLifecycleOwner = null
            }
        }
    }

    // ─── Overlay Remove ──────────────────────────────────────────
    fun removeAODOverlay() {
        AodNotifications.endSession()
        Handler(Looper.getMainLooper()).post {
            val view = overlayView ?: run {
                Log.d("HKAOD", "removeAODOverlay — nothing to remove")
                return@post
            }
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            try {
                overlayLifecycleOwner?.onPause()
                overlayLifecycleOwner?.onDestroy()
                wm.removeView(view)
                Log.d("HKAOD", "AOD Overlay removed")
            } catch (e: Exception) {
                Log.e("HKAOD", "removeView FAILED: ${e.message}")
            } finally {
                overlayView           = null
                overlayLifecycleOwner = null
            }
        }
    }

    // ─── Notification Listener ───────────────────────────────────
    // Keep the component name so existing notification access survives the update.
    class AODNotificationListener : AodListener()
}

// ─── OverlayLifecycleOwner ───────────────────────────────────────
class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store             = ViewModelStore()
    private val controller        = SavedStateRegistryController.create(this)

    override val lifecycle:          Lifecycle          get() = lifecycleRegistry
    override val viewModelStore:     ViewModelStore     get() = store
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    fun onCreate() {
        controller.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }
    fun onStart()   { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)   }
    fun onResume()  { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)  }
    fun onPause()   { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)   }
    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }
}

