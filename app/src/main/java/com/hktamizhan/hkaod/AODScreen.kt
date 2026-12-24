package com.hktamizhan.hkaod

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt
@Composable
internal fun ClockPage() {
    val context = LocalContext.current
    val prefs = context.settings()
    val showCharging = prefs.getBoolean("ambient_charging_speed", true)
    val is24Hour = prefs.getBoolean("time_format_24", false)
    val clockStyle by ClockStyleRepository.style.collectAsState()
    val clockSize by ClockStyleRepository.size.collectAsState()
    val customFont by ClockStyleRepository.customFont.collectAsState()
    val useCustomFont by ClockStyleRepository.useCustomFont.collectAsState()
    val clockFontFamily = if (useCustomFont && customFont != null) customFont!!
                          else ClockStyleRepository.fontFamilyFor(clockStyle)
    LaunchedEffect(Unit) { ClockStyleRepository.loadFromPrefs(context) }
    var currentTime by remember { mutableStateOf("") }
    var currentDate by remember { mutableStateOf("") }
    LaunchedEffect(is24Hour) {
        while (true) {
            val cal     = Calendar.getInstance()
            val timeFmt = SimpleDateFormat(if (is24Hour) "HH:mm" else "hh:mm", Locale.getDefault())
            val dateFmt = SimpleDateFormat("EEE, dd MMMM", Locale.getDefault())
            currentTime = timeFmt.format(cal.time)
            currentDate = dateFmt.format(cal.time)
            delay(1000L)
        }
    }

    // Element positions (x/y fractions, scale, visibility)
    val clockPos    = AODPositions.read(prefs, "clock")
    val datePos     = AODPositions.read(prefs, "date")
    val chargingPos = AODPositions.read(prefs, "charging")
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var isCharging      by remember { mutableStateOf(false) }
    var isPlugged       by remember { mutableStateOf(false) }
    var chargingWatts   by remember { mutableStateOf("") }
    var chargingLabel   by remember { mutableStateOf("") }
    var batteryLevel    by remember { mutableIntStateOf(0) }
    var remainingTime   by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val level   = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale   = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val status  = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)

                // Instant level / charging-state update on plug, unplug or % change.
                // The rate (W / mA), charging label and time estimates are computed in
                // the dynamic polling loop below so they refresh every second.
                batteryLevel = if (scale > 0) (level * 100 / scale) else batteryLevel
                isCharging   = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                isPlugged    = plugged > 0
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }

    // Keeps the charge-counter anchor and unit detection between poll ticks.
    val chargingReader = remember { ChargingIntelReader() }

    // Dynamic battery/charging poll — refreshes the live rate (W / mA), the
    // charging label, the charge ETA and the discharge estimate every second.
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val reading = chargingReader.read(context)

                batteryLevel = reading.levelPercent
                isCharging   = reading.isCharging
                isPlugged    = reading.isPlugged

                // Re-read the live settings so toggling them from the app is
                // reflected without recreating the overlay.
                val showWatts = prefs.getBoolean("charging_show_watts", true)

                if (reading.isCharging || reading.isPlugged) {
                    // Show the signed value while a charger is attached but the
                    // battery is not actually charging, so a charger that can't
                    // keep up ("leeching") is visible as negative wattage.
                    val displayWatts = if (reading.isCharging) reading.watts else reading.signedWatts
                    chargingWatts = when {
                        !reading.hasCurrent -> ""
                        showWatts -> if (displayWatts < -0.05f) "%+.1f W".format(displayWatts)
                                     else "%.1f W".format(displayWatts)
                        else -> if (reading.signedCurrentMa < -0.5f)
                            "%+.0f mA".format(reading.signedCurrentMa)
                        else "%.0f mA".format(reading.currentMa)
                    }

                    // Charger-side wattage is not exposed by any public API, and
                    // battery watts are always lower than the charger's rating
                    // (an 18W charger puts ~4A ≈ 14W into the battery). The
                    // current actually flowing into the battery is the most
                    // consistent cross-device signal for the charge speed.
                    chargingLabel = when {
                        reading.isDrainingWhilePlugged -> "Charger not keeping up"
                        !reading.isCharging -> "Charger connected · not charging"
                        reading.plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless Charging"
                        reading.currentMa >= 5000f -> "Super Fast Charging"
                        reading.currentMa >= 2500f -> "Fast Charging"
                        reading.currentMa >= 1000f -> "Charging"
                        else                       -> "Slow Charging"
                    }

                    // Estimated time until full = remaining capacity ÷ live current.
                    remainingTime = when {
                        !reading.isCharging -> ""
                        reading.levelPercent >= 100 -> "Fully charged"
                        !reading.hasCurrent || reading.currentMa < 20f -> ""
                        reading.chargeCounterUah <= 0L || reading.levelPercent !in 1..99 -> ""
                        else -> {
                            val counter = reading.chargeCounterUah
                            val pct     = reading.levelPercent
                            val fullUah      = counter * 100L / pct
                            val remainingUah = (fullUah - counter).coerceAtLeast(0L)
                            val remainingMah = remainingUah / 1000L
                            if (remainingMah > 20_000L) {
                                ""  // absurd extrapolation → sensor noise
                            } else {
                                val hoursToFull = remainingUah.toFloat() / (reading.currentMa * 1000f)
                                val hh = hoursToFull.toInt()
                                val mm = ((hoursToFull - hh) * 60).toInt()
                                when {
                                    hoursToFull > 500f -> ""
                                    hh > 0 -> "${hh}h ${mm}m until full"
                                    mm > 0 -> "${mm}m until full"
                                    else   -> ""
                                }
                            }
                        }
                    }
                } else {
                    chargingWatts = ""
                    chargingLabel = ""
                    // Discharge estimate (time left on battery), best source first:
                    //  1. Android 12+ system prediction (based on usage history)
                    //  2. HKAOD's learned average drain rate (BatteryDrainTracker)
                    //  3. Live current — pessimistic, because the AOD itself keeps
                    //     the screen on, so it is marked approximate ("~").
                    val systemHours: Float? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                        pm.batteryDischargePrediction?.toMillis()
                            ?.takeIf { it > 0 }
                            ?.let { it / 3_600_000f }
                    } else null
                    val learnedHours = BatteryDrainTracker.hoursLeft(context, reading.levelPercent)
                    val liveHours: Float? =
                        if (reading.hasCurrent && reading.currentMa >= 20f && reading.chargeCounterUah > 0)
                            reading.chargeCounterUah / (reading.currentMa * 1000f)
                        else null

                    remainingTime = when {
                        systemHours != null  -> BatteryDrainTracker.format(systemHours)
                        learnedHours != null -> BatteryDrainTracker.format(learnedHours)
                        else                 -> BatteryDrainTracker.format(liveHours, approximate = true)
                    }
                }
            } catch (e: Exception) {
                Log.w("HKAOD", "Charging Intel poll failed: ${e.message}")
            }
            delay(1000L)
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { containerSize = it }) {
        // Clock
        if (clockPos.visible) {
            AODPlacedElement(pos = clockPos, containerPx = containerSize) {
                AODClock(
                    time       = currentTime,
                    fontFamily = clockFontFamily,
                    fontSize   = clockSize,
                    textAlign  = aodTextAlign(clockPos.align)
                )
            }
        }

        // Date
        if (datePos.visible) {
            AODPlacedElement(pos = datePos, containerPx = containerSize) {
                Text(
                    text      = currentDate,
                    color     = Color.White,
                    fontSize = textSize(16),
                    fontWeight = textWeight(FontWeight.Bold),
                    textAlign = aodTextAlign(datePos.align)
                )
            }
        }

        // Charging / Battery
        if (showCharging && chargingPos.visible) {
            AODPlacedElement(pos = chargingPos, containerPx = containerSize) {
                if (isCharging || isPlugged) {
                    AODChargingRow(
                        level  = batteryLevel,
                        watts  = chargingWatts,
                        label  = chargingLabel,
                        eta    = remainingTime,
                        align  = chargingPos.align,
                        modifier = Modifier.widthIn(max = 320.dp)
                    )
                } else {
                    AODBatteryRow(
                        level = batteryLevel,
                        remainingTime = remainingTime,
                        align = chargingPos.align,
                        modifier = Modifier.widthIn(max = 320.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun aodTextAlign(align: String): TextAlign = when (align) {
    "start" -> TextAlign.Start
    "end"   -> TextAlign.End
    else    -> TextAlign.Center
}

fun aodAlignment(align: String): Alignment.Horizontal = when (align) {
    "start" -> Alignment.Start
    "end"   -> Alignment.End
    else    -> Alignment.CenterHorizontally
}

@Composable
fun BoxScope.AODPlacedElement(
    pos: AODPosition,
    containerPx: IntSize,
    content: @Composable BoxScope.() -> Unit
) {
    // The anchor is the CENTER of the element: x/y fractions position the
    // element's centre, and scaling pivots about the centre so it never drifts.
    var elemSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier = Modifier
            .wrapContentSize()
            .onSizeChanged { elemSize = it }
            // offset FIRST, graphicsLayer INSIDE: scaling then pivots about the
            // element's own centre, so it stays pinned to x/y at any scale.
            .offset {
                IntOffset(
                    (pos.x * containerPx.width - elemSize.width / 2f).roundToInt(),
                    (pos.y * containerPx.height - elemSize.height / 2f).roundToInt()
                )
            }
            .graphicsLayer {
                val s = pos.scale
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
    ) { content() }
}

@Composable
fun AODClock(
    time:       String,
    fontFamily: FontFamily,
    fontSize:   Float = 80f,
    textAlign:  TextAlign = TextAlign.Center,
    modifier:   Modifier = Modifier
) {
    Text(
        text          = time,
        fontSize      = fontSize.sp,
        fontWeight    = FontWeight.Thin,
        color         = Color.White,
        fontFamily    = fontFamily,
        letterSpacing = 4.sp,
        modifier      = modifier,
        textAlign     = textAlign
    )
}
@Composable
fun AODChargingRow(
    level: Int,
    watts: String,
    label: String,
    eta: String,
    align: String = "center",
    modifier: Modifier = Modifier
) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.5f,
        targetValue  = 1f,
        animationSpec = infiniteRepeatable(
            animation  = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    val textAlign = aodTextAlign(align)

    Column(
        modifier = modifier,
        horizontalAlignment = aodAlignment(align)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = when (align) {
                "start" -> Arrangement.Start
                "end"   -> Arrangement.End
                else    -> Arrangement.Center
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter            = painterResource(id = R.drawable.lighting),
                contentDescription = null,
                tint               = Color.White.copy(pulse),
                modifier           = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            // Battery % stays visible while charging.
            Text(
                text       = "$level%",
                color      = Color.White,
                fontSize = textSize(15),
                fontWeight = textWeight(FontWeight.Medium)
            )
            if (watts.isNotEmpty()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "·", color = Color.White.copy(0.5f), fontSize = textSize(15))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text       = watts,
                    color      = Color.White,
                    fontSize = textSize(15),
                    fontWeight = textWeight(FontWeight.Medium)
                )
            }
        }
        if (label.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text     = label,
                color    = Color.White.copy(0.7f),
                fontSize = textSize(16),
                modifier = Modifier.fillMaxWidth(),
                textAlign = textAlign
            )
        }
        if (eta.isNotEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text     = eta,
                color    = Color.White.copy(0.5f),
                fontSize = textSize(13),
                modifier = Modifier.fillMaxWidth(),
                textAlign = textAlign
            )
        }
    }
}

@Composable
fun AODBatteryRow(
    level: Int,
    remainingTime: String,
    align: String = "center",
    modifier: Modifier = Modifier
) {
    val textAlign = aodTextAlign(align)
    Column(
        modifier = modifier,
        horizontalAlignment = aodAlignment(align)
    ) {
        Text(
            text       = "$level%",
            color      = Color.White,
            fontSize = textSize(15),
            fontWeight = textWeight(FontWeight.Medium),
            modifier   = Modifier.fillMaxWidth(),
            textAlign  = textAlign
        )
        if (remainingTime.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text     = remainingTime,
                color    = Color.White.copy(0.7f),
                fontSize = textSize(18),
                modifier = Modifier.fillMaxWidth(),
                textAlign = textAlign
            )
        }
    }

}
@Composable
internal fun AODMediaControlsRow(
    transportControls: android.media.session.MediaController.TransportControls,
    isPlaying: Boolean,
    trackName: String,
    align: String = "center",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val swipeSteps = remember {
        context.getSharedPreferences("HKAOD_PREFS", Context.MODE_PRIVATE)
            .getInt("volume_swipe_steps", (maxVol / 3).coerceAtLeast(1))
            .coerceIn(1, maxVol)
    }
    // swipeSteps = number of system volume levels changed per full swipe
    // (a 300dp horizontal drag), range 1..system max volume.
    val levelsPerSwipeFraction = swipeSteps.toFloat() / maxVol

    var currentVol by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var showSlider by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var sliderProgress by remember { mutableFloatStateOf(currentVol.toFloat() / maxVol) }
    val volumeIcon = when {
        currentVol == 0 -> Icons.Default.VolumeOff
        currentVol <= maxVol / 3 -> Icons.Default.VolumeDown
        else -> Icons.Default.VolumeUp
    }

    // Auto-hide the slider 2 s after the gesture ends — never mid-drag.
    LaunchedEffect(showSlider, isDragging) {
        if (showSlider && !isDragging) {
            delay(2000L)
            showSlider = false
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(
            visible = showSlider,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Slider(
                    value = sliderProgress,
                    onValueChange = { sliderProgress = it },
                    onValueChangeFinished = {
                        val vol = (sliderProgress * maxVol).toInt().coerceIn(0, maxVol)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0)
                        currentVol = vol
                    },
                    valueRange = 0f..1f,
                    steps = maxVol - 1,
                    modifier = Modifier.fillMaxWidth(0.7f).height(24.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(0.3f)
                    )
                )
                if (trackName.isNotEmpty()) {
                    Text(
                        text = trackName,
                        color = Color.White.copy(0.6f),
                        fontSize = textSize(12),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = aodTextAlign(align)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(0.85f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { transportControls.skipToPrevious() }
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Previous",
                    tint = Color.White.copy(0.8f),
                    modifier = Modifier.size(32.dp)
                )
            }

            Spacer(modifier = Modifier.width(24.dp))

            IconButton(
                onClick = {
                    if (isPlaying) transportControls.pause()
                    else transportControls.play()
                }
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(40.dp)
                )
            }

            Spacer(modifier = Modifier.width(24.dp))

            IconButton(
                onClick = { transportControls.skipToNext() }
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White.copy(0.8f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        // Volume button — centered below transport controls
        Box(
            modifier = Modifier
                .size(48.dp)
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            showSlider = true
                            isDragging = true
                            currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            sliderProgress = currentVol.toFloat() / maxVol
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val fullSwipePx = 300.dp.toPx()
                            sliderProgress = (sliderProgress +
                                    dragAmount.x / fullSwipePx * levelsPerSwipeFraction)
                                .coerceIn(0f, 1f)
                            val newVol = (sliderProgress * maxVol).toInt().coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                            currentVol = newVol
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = {
                            isDragging = false
                            showSlider = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = volumeIcon,
                contentDescription = "Volume",
                tint = Color.White.copy(0.8f),
                modifier = Modifier.size(32.dp)
            )
        }
    }
}
@Composable
fun AODOverlayScreen(
    isAlwaysOn: Boolean,
    onDismiss: () -> Unit,
    onTimeout: () -> Unit = onDismiss
) {
    val context = LocalContext.current

    // The overlay is created when the screen turns off (Always-On mode) or by
    // a wake gesture (non-always-on mode). The
    // auto-dismiss timer must only run while the display is actually ON —
    // otherwise the overlay would remove itself seconds after screen-off,
    // long before a wake gesture ever wakes the screen, so the
    // gesture would reveal the plain lock screen instead of the AOD.
    var displayOn by remember { mutableStateOf(isDisplayOn(context)) }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON  -> displayOn = true
                    Intent.ACTION_SCREEN_OFF -> displayOn = false
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        onDispose { context.unregisterReceiver(receiver) }
    }

    // A gesture wakes the display and creates the overlay almost in the same
    // instant — re-check the display state once shortly after to cover that race.
    LaunchedEffect(Unit) {
        delay(500L)
        displayOn = isDisplayOn(context)
    }

    AODScreen(
        onDismiss = onDismiss,
        onTimeout = onTimeout,
        displayOn = displayOn,
        isAlwaysOn = isAlwaysOn
    )
}

private fun isDisplayOn(context: Context): Boolean {
    return try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isInteractive
    } catch (_: Exception) {
        true
    }
}
