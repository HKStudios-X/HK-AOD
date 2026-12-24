package com.hktamizhan.hkaod

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private fun importClockFontFromUri(context: Context, uri: Uri): String? {
    val fileName = queryDisplayName(context, uri) ?: "Custom font"
    val lower = fileName.lowercase()
    if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) return null

    val bytes = try {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (e: Exception) {
        null
    } ?: return null

    val prettyName = fileName.substringBeforeLast('.', fileName)
    return ClockStyleRepository.importCustomFont(context, bytes, prettyName)
}

internal fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DisplaySettings(onPositions: () -> Unit, onTypography: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.settings()
    val style by ClockStyleRepository.style.collectAsState()
    val size by ClockStyleRepository.size.collectAsState()
    val customName by ClockStyleRepository.customFontName.collectAsState()
    val useCustom by ClockStyleRepository.useCustomFont.collectAsState()
    var picker by remember { mutableStateOf(false) }
    val importFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && importClockFontFromUri(context, uri) == null) {
            Toast.makeText(context, "Choose a valid .ttf or .otf file.", Toast.LENGTH_LONG).show()
        }
    }
    var timeout by remember { mutableIntStateOf(prefs.getInt("aod_timeout_seconds", 10)) }
    var alertSeconds by remember {
        mutableIntStateOf(prefs.getInt("notification_alert_seconds", 6).coerceIn(2, 30))
    }
    val alwaysOn = prefs.getBoolean("ambient_enabled", false)
    var followDevice by remember { mutableStateOf(prefs.getBoolean(DEVICE_BRIGHTNESS, true)) }
    var brightness by remember {
        mutableIntStateOf(prefs.getInt(MANUAL_BRIGHTNESS, DEFAULT_BRIGHTNESS_PERCENT).coerceIn(1, 100))
    }
    var controls by remember { mutableStateOf(prefs.getBoolean("ambient_media_controls", true)) }
    val maxVolume = remember {
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
            .getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    var steps by remember {
        mutableIntStateOf(prefs.getInt("volume_swipe_steps", (maxVolume / 3).coerceAtLeast(1)).coerceIn(1, maxVolume))
    }
    SettingsPage {
        Group {
            SettingRow(Icons.Default.FormatSize, "Global typography", "App and AOD fonts, size and weight",
                onClick = onTypography)
        }
        SectionLabel("Clock and layout")
        Group {
            SettingRow(Icons.Default.Schedule, "Clock style",
                if (useCustom) customName else style.label) { picker = true }
            RangeSetting("Clock size", "${size.roundToInt()} sp", size, 40f..140f, 49) {
                ClockStyleRepository.setSize(context, (it / 2f).roundToInt() * 2f)
            }
            Toggle("time_format_24", "24-hour clock")
            SettingRow(Icons.Default.TextFields, "Import clock font", "Choose a TTF or OTF file") {
                importFont.launch(arrayOf("*/*"))
            }
            if (useCustom) TextButton(
                onClick = { ClockStyleRepository.clearCustomFont(context) },
                modifier = Modifier.padding(horizontal = 12.dp)
            ) { Text("Restore preset font") }
            SettingRow(Icons.Default.Dashboard, "AOD page layout", "Move, resize or hide items on every AOD screen", onClick = onPositions)
        }
        SectionLabel("AOD brightness")
        Group {
            Toggle(DEVICE_BRIGHTNESS, "Use device brightness",
                "Follow the phone’s brightness, including adaptive brightness when enabled.",
                default = true) { followDevice = it }
            if (!followDevice) {
                RangeSetting("Manual brightness", "$brightness%", brightness.toFloat(), 1f..100f, 0) {
                    brightness = it.roundToInt().coerceIn(1, 100)
                    prefs.edit().putInt(MANUAL_BRIGHTNESS, brightness).apply()
                }
            }
        }
        SectionLabel("After a gesture")
        Group {
            RangeSetting("Display timeout", "$timeout s", timeout.toFloat(), 5f..60f, 10) {
                timeout = (it / 5f).roundToInt() * 5
                prefs.edit().putInt("aod_timeout_seconds", timeout).apply()
            }
            if (alwaysOn) Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                Detail("While charging-only mode is active, this timer returns you to Charging. Otherwise Always-on display keeps the current page.")
            }
        }
        SectionLabel("Clock page")
        Group {
            Toggle("ambient_charging_speed", "Battery and charging", "Show battery level and charging estimates.", default = true)
            Toggle("charging_show_watts", "Show watts", "Use milliamps when off.", default = true)
        }
        SectionLabel("Music page")
        Group {
            Toggle("ambient_media_intel", "Now playing", "Show the title and artist.", default = true)
            ArtPicker(PageArt.Music, "Player animation")
            Toggle("ambient_media_controls", "Media controls", "Hold the volume icon and drag to adjust.", default = true) { controls = it }
            Toggle("music_first_when_playing", "Music first when playing",
                "Wake gestures open the music page instead of the clock while music is playing.")
            if (controls && maxVolume > 1) {
                RangeSetting("Volume steps per swipe", "$steps / $maxVolume", steps.toFloat(),
                    1f..maxVolume.toFloat(), maxVolume - 2) {
                    steps = it.roundToInt()
                    prefs.edit().putInt("volume_swipe_steps", steps).apply()
                }
            }
        }
        SectionLabel("Charging page")
        Group {
            Toggle(KEEP_CHARGING_PAGE, "Always on for charging intel",
                "Keep only the Charging page on while locked and plugged in. Other pages return here after the display timeout. Unplug to resume normal behavior.")
            ArtPicker(PageArt.Charging, "Charging animation")
            Detail("While plugged in, the AOD opens on this animation with battery level, charging rate and time to full. Adjust the layout under AOD page layout → Charging.")
        }
        SectionLabel("Notifications page")
        Group {
            Toggle("ambient_notifications", "Notification stack", "Show active notifications on the third page.", default = true)
            Toggle("notification_arrivals", "Incoming alerts", "Wake the display for new alerts when the stack is enabled.", default = true)
            RangeSetting("Alert preview time", "$alertSeconds s", alertSeconds.toFloat(), 2f..30f, 28) {
                alertSeconds = it.roundToInt().coerceIn(2, 30)
                prefs.edit().putInt("notification_alert_seconds", alertSeconds).apply()
            }
            Detail("How long a new-notification preview stays on screen before the display turns off.")
            Toggle("show_notification_content", "Show notification content",
                "Show titles and messages on the lock screen, including incoming alerts. Android privacy settings still apply.")
        }
        SectionLabel("Phone calls")
        Group {
            Toggle("ambient_call_intel", "Incoming call screen",
                "Allow Phone state and Call controls in App access to answer or decline calls.", default = true)
        }
    }
    if (picker) {
        ModalBottomSheet(onDismissRequest = { picker = false }) {
            Text("Clock style", Modifier.padding(horizontal = 22.dp), style = MaterialTheme.typography.titleLarge)
            LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
                items(ClockStyle.entries.toList()) { preset ->
                    val selected = !useCustom && style == preset
                    Row(Modifier.fillMaxWidth().clickable {
                        ClockStyleRepository.setStyle(context, preset)
                        picker = false
                    }.padding(horizontal = 22.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("12:00", Modifier.weight(1f), fontSize = 28.sp,
                            fontFamily = ClockStyleRepository.fontFamilyFor(preset),
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)
                        Text(preset.label, Modifier.weight(1f))
                        RadioButton(selected, onClick = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtPicker(page: PageArt, title: String) {
    val prefs = LocalContext.current.settings()
    var selected by remember(page) { mutableStateOf(page.read(prefs)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().background(
            androidx.compose.ui.graphics.Color.Black, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center) {
            AnimatedArt(selected.res, true, Modifier.size(148.dp))
        }
        page.options.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { art ->
                    FilterChip(art == selected, {
                        selected = art
                        prefs.edit().putString(page.prefKey, art.key).apply()
                    }, label = { Text(art.title) }, modifier = Modifier.weight(1f),
                        leadingIcon = if (art == selected) {
                            { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }
                        } else null)
                }
            }
        }
    }
}
