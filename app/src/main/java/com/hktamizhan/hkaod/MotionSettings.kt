package com.hktamizhan.hkaod

import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// A restored backup from a different phone must not configure this accelerometer.
private fun sensorId(sensor: Sensor) =
    "${Build.MANUFACTURER}/${Build.MODEL}/${sensor.vendor}/${sensor.name}/${sensor.version}"

internal fun loadCalibration(prefs: SharedPreferences, sensor: Sensor): MotionThresholds? {
    if (prefs.getString("motion_sensor", null) != sensorId(sensor)) return null
    val profile = MotionThresholds(
        gravity = prefs.getFloat("motion_gravity", 0f),
        lift = prefs.getFloat("motion_lift", 0f),
        shake = prefs.getFloat("motion_shake", 0f)
    )
    if (profile.gravity !in 8.8f..10.8f) return null
    // Map the previous magnitude-based profile back to its measured noise.
    if (profile.lift in 1.15f..2.35f && profile.shake in 1.65f..3.05f) {
        val noise = (profile.lift - 1.15f) / 6f
        return MotionThresholds(profile.gravity, 5f + 2f * noise, 12.5f + 5f * noise)
    }
    return profile.takeIf { it.lift in 5f..5.4f && it.shake in 12.5f..13.5f }
}

private fun SharedPreferences.saveCalibration(sensor: Sensor, thresholds: MotionThresholds?) {
    edit().apply {
        if (thresholds == null) {
            remove("motion_sensor")
            remove("motion_gravity")
            remove("motion_lift")
            remove("motion_shake")
        } else {
            putString("motion_sensor", sensorId(sensor))
            putFloat("motion_gravity", thresholds.gravity)
            putFloat("motion_lift", thresholds.lift)
            putFloat("motion_shake", thresholds.shake)
        }
    }.apply()
}

private suspend fun measure(manager: SensorManager, sensor: Sensor, progress: (Float) -> Unit): MotionThresholds? {
    // Give the user a second to let go, then sample at 50 Hz for a reliable noise estimate.
    delay(1000)
    val samples = RestCalibration()
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            samples.sample(event.values[0], event.values[1], event.values[2])
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    if (!manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)) return null
    return try {
        for (i in 1..30) {
            delay(100)
            progress(i / 30f)
        }
        samples.result()
    } finally {
        manager.unregisterListener(listener)
    }
}

@Composable
internal fun MotionSettings(openSetup: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.settings()
    val manager = remember { context.getSystemService(SensorManager::class.java) }
    val sensor = remember { manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val proximity = remember { manager?.getDefaultSensor(Sensor.TYPE_PROXIMITY) }
    val status = serviceStatus()
    var calibrated by remember { mutableStateOf(sensor?.let { loadCalibration(prefs, it) }) }
    var sensitivity by remember { mutableFloatStateOf(prefs.getFloat("shake_enabled_sens", 3f)) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var message by remember { mutableStateOf<String?>(null) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val thresholds = calibrated ?: MotionThresholds()
    LaunchedEffect(running, lifecycle) {
        if (!running || manager == null || sensor == null) return@LaunchedEffect
        if (lifecycle != Lifecycle.State.RESUMED) {
            running = false
            message = "Calibration stopped. Try again with this screen open."
            return@LaunchedEffect
        }
        val result = try {
            measure(manager, sensor) { progress = it }
        } catch (_: SecurityException) {
            null
        }
        if (result == null) {
            message = "Couldn’t get a stable reading. Keep the phone still and try again."
        } else {
            prefs.saveCalibration(sensor, result)
            calibrated = result
            message = "Calibration saved. Both thresholds will apply when the screen turns off."
        }
        running = false
    }
    SettingsPage {
        if (status != ServiceStatus.CONNECTED) {
            Group {
                SettingRow(Icons.Default.AccessibilityNew, "Connect wake gestures",
                    status.description, onClick = openSetup)
            }
        }
        SectionLabel("Wake gestures")
        Group {
            if (proximity != null) {
                Toggle("wave_enabled", "Wave to wake",
                    "Briefly cover and uncover the proximity sensor near the top of the phone.")
            } else {
                Box(Modifier.padding(20.dp)) { Detail("Wave needs a proximity sensor. None was detected.") }
            }
            if (sensor != null) {
                Toggle("lift_enabled", "Lift to wake",
                    "Tilt the phone toward you from face up or upside down within 1.5 seconds.")
                Toggle("shake_enabled", "Shake to wake",
                    "Hold the phone in portrait and quickly shake left, right, then left.")
                RangeSetting("Shake sensitivity", "${sensitivity.roundToInt()} / 5", sensitivity, 1f..5f, 3) {
                    sensitivity = it.roundToInt().toFloat()
                    prefs.edit().putFloat("shake_enabled_sens", sensitivity).apply()
                }
            }
        }
        SectionLabel("Pocket")
        Group {
            if (proximity != null) {
                Toggle("pocket_detection_enabled", "Pocket detection",
                    "Global: while the proximity sensor stays covered for 800 ms, the AOD hides, wake gestures are ignored, and a locked screen locks off. Taking the phone out wakes the AOD again.")
            } else {
                Box(Modifier.padding(20.dp)) { Detail("Pocket detection needs a proximity sensor. None was detected.") }
            }
        }
        if (sensor == null) {
            Detail("Lift and shake need an accelerometer. None was detected.")
            return@SettingsPage
        }
        SectionLabel("Accelerometer")
        Group {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Auto-calibration", style = MaterialTheme.typography.titleLarge)
                Detail(sensor.name)
                Text("Place the phone on a steady surface. Keep it still for four seconds while HK AOD measures gravity and sensor noise.")
                if (running) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text(if (progress == 0f) "Let the phone settle…" else "Measuring… ${(progress * 100).roundToInt()}%")
                    TextButton(onClick = { running = false }) { Text("Cancel") }
                } else {
                    message?.let { Detail(it) }
                    Button(onClick = { progress = 0f; message = null; running = true }) {
                        Text(if (calibrated == null) "Calibrate automatically" else "Calibrate again")
                    }
                }
                HorizontalDivider()
                Text(if (calibrated == null) "Default thresholds" else "Device thresholds",
                    style = MaterialTheme.typography.titleMedium)
                listOf(
                    "Gravity at rest" to thresholds.gravity,
                    "Lift · minimum Y" to thresholds.lift,
                    "Shake · horizontal" to thresholds.shakeAt(sensitivity)
                ).forEach { (name, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Detail(name)
                        Text("%.2f m/s²".format(value))
                    }
                }
                if (calibrated != null && !running) {
                    TextButton(onClick = {
                        prefs.saveCalibration(sensor, null)
                        calibrated = null
                        message = null
                    }) { Text("Reset calibration") }
                }
            }
        }
    }
}
