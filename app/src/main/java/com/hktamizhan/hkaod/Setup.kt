package com.hktamizhan.hkaod

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

fun isIgnoringBatteryOptimizations(context: Context): Boolean = try {
    val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
    pm.isIgnoringBatteryOptimizations(context.packageName)
} catch (_: Exception) {
    false
}

private fun openBatteryOptimization(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }
}

fun notificationListenerEnabled(context: Context): Boolean {
    return NotificationManagerCompat.getEnabledListenerPackages(context)
        .contains(context.packageName)
}

fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val expectedServiceName = ComponentName(context, AODService::class.java)
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false

    return enabledServices.split(':').any {
        ComponentName.unflattenFromString(it) == expectedServiceName
    }
}

internal enum class ServiceStatus(val description: String) {
    CONNECTED("Accessibility service connected"),
    DISCONNECTED("Service disconnected. Turn HKAOD off and back on in Accessibility → Installed services."),
    DISABLED("Enable HKAOD in Accessibility → Installed services to use wake gestures.")
}

@Composable
internal fun serviceStatus(): ServiceStatus {
    val context = LocalContext.current
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val connected by AODService.connected.collectAsState()
    return remember(state, connected) {
        when {
            connected -> ServiceStatus.CONNECTED
            isAccessibilityServiceEnabled(context) -> ServiceStatus.DISCONNECTED
            else -> ServiceStatus.DISABLED
        }
    }
}

@Composable
internal fun SetupScreen(onFinish: (() -> Unit)? = null) {
    val context = LocalContext.current
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var revision by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        revision++
        if (granted) AODService.getService()?.listenForCalls()
    }
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun settings(action: String, packageUri: Boolean = false) {
        val intent = Intent(action)
        if (packageUri) intent.data = Uri.parse("package:${context.packageName}")
        runCatching { context.startActivity(intent) }.onFailure {
            if (action == Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) openBatteryOptimization(context)
            else context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
    fun permission(permission: String) {
        if (granted(permission)) settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)
        else request.launch(permission)
    }
    val status = serviceStatus()
    val active = status == ServiceStatus.CONNECTED
    val listener = remember(state) { notificationListenerEnabled(context) }
    val battery = remember(state) { isIgnoringBatteryOptimizations(context) }
    val phone = remember(state, revision) { granted(Manifest.permission.READ_PHONE_STATE) }
    SettingsPage {
        if (onFinish != null) {
            Spacer(Modifier.height(12.dp))
            Text("Welcome to HK AOD", style = MaterialTheme.typography.headlineMedium)
            Detail("Set up your lock screen now or return to App access from Settings.")
        }
        SectionLabel("Required for the display")
        Group {
            SettingRow(Icons.Default.AccessibilityNew, "Accessibility service",
                "${status.description} HK AOD draws the clock over the lock screen and turns off the display after the timeout.",
                active) { settings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        }
        SectionLabel("Optional access")
        Group {
            SettingRow(Icons.Default.Phone, "Phone state", "Detect incoming calls and pause gestures during a call.", phone) {
                permission(Manifest.permission.READ_PHONE_STATE)
            }
            val answer = remember(state, revision) { granted(Manifest.permission.ANSWER_PHONE_CALLS) }
            SettingRow(Icons.Default.Call, "Call controls", "Answer or decline ringing calls on the lock screen.", answer) {
                permission(Manifest.permission.ANSWER_PHONE_CALLS)
            }
            SettingRow(Icons.Default.Notifications, "Notification access",
                "Read alerts and media controls for the lock screen.", listener) {
                settings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val notifications = remember(state, revision) { granted(Manifest.permission.POST_NOTIFICATIONS) }
                SettingRow(Icons.Default.NotificationsActive, "Service notification",
                    "Show when HK AOD is running.", notifications) { permission(Manifest.permission.POST_NOTIFICATIONS) }
            }
            SettingRow(Icons.Default.BatteryFull, "Battery optimization",
                if (battery) "Unrestricted" else "Allow background operation if gestures stop working.", battery) {
                if (battery) openBatteryOptimization(context)
                else settings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true)
            }
        }
        if (onFinish != null) Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
            Text(if (active) "Continue" else "Set up later")
        }
    }
}
