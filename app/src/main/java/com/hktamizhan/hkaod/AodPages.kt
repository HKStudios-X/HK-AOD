package com.hktamizhan.hkaod

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.*
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

internal data class ArtOption(val key: String, val title: String, val res: Int)

internal enum class PageArt(val prefKey: String, val options: List<ArtOption>) {
    Music("music_art", listOf(
        ArtOption("Vinyl", "Vinyl", R.raw.music_vinyl),
        ArtOption("Spectrum", "Spectrum", R.raw.music_spectrum),
        ArtOption("Orbit", "Orbit", R.raw.music_orbit),
        ArtOption("Cassette", "Cassette", R.raw.music_cassette)
    )),
    Charging("charging_art", listOf(
        ArtOption("Core", "Power Core", R.raw.charge_core),
        ArtOption("Cells", "Cells", R.raw.charge_cells),
        ArtOption("Circuit", "Circuit", R.raw.charge_circuit),
        ArtOption("Wireless", "Wireless", R.raw.charge_wireless)
    ));

    // Legacy charging selections use music keys. Both picker and AOD fall back to Power Core.
    fun resolve(key: String?) = options.firstOrNull { it.key == key } ?: options.first()
    fun read(prefs: android.content.SharedPreferences) = resolve(prefs.getString(prefKey, null))
}

@Composable
internal fun AnimatedArt(res: Int, playing: Boolean, modifier: Modifier) {
    val art by rememberLottieComposition(LottieCompositionSpec.RawRes(res))
    LottieAnimation(composition = art, modifier = modifier, isPlaying = playing,
        restartOnPlay = false, iterations = LottieConstants.IterateForever)
}

private val muted = Color(0xFFAAAAAA)
private val panel = Color.Black
private val thinLine = BorderStroke(1.dp, Color(0xFF424242))

/** One-shot check used at wake time for the music-first setting. */
private fun isMusicPlayingNow(context: android.content.Context): Boolean {
    if (!notificationListenerEnabled(context)) return false
    val manager = context.getSystemService(MediaSessionManager::class.java) ?: return false
    val component = ComponentName(context, AODService.AODNotificationListener::class.java)
    val sessions = runCatching { manager.getActiveSessions(component) }.getOrNull().orEmpty()
    return sessions.any { it.playbackState?.state == PlaybackState.STATE_PLAYING }
}

internal fun aodLandingPage(viewStack: Boolean, plugged: Boolean, musicFirst: Boolean): Int = when {
    viewStack -> 2
    plugged -> CHARGING_PAGE
    musicFirst -> 1
    else -> 0
}

@Composable
internal fun AODScreen(
    onDismiss: () -> Unit,
    onTimeout: () -> Unit,
    displayOn: Boolean,
    isAlwaysOn: Boolean
) {
    var viewStack by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val musicFirstWhenPlaying =
        context.settings().getBoolean("music_first_when_playing", false)
    val call by AODService.incomingCall.collectAsState()
    val notices by AodNotifications.state.collectAsState()
    val alert = notices.arrival
    val incoming = notices.stack.firstOrNull { it.key == alert?.key }
    var interactionKey by remember { mutableIntStateOf(0) }
    val timeout by rememberUpdatedState(onTimeout)
    val timeoutMs = remember {
        context.settings().getInt("aod_timeout_seconds", 10).coerceIn(2, 60) * 1000L
    }
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(alert) {
        if (alert != null) {
            delay((alert.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            AodNotifications.dismiss(alert)
            // An expired preview turns the display off instead of falling
            // back to the clock/music AOD page.
            AODService.getService()?.dismissAlertToScreenOff()
        }
    }
    val plugged by AODService.pluggedIn.collectAsState()
    TextTheme(TextTarget.AOD) {
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.any { it.changedToDownIgnoreConsumed() || it.changedToUpIgnoreConsumed() }) {
                        AodNotifications.interact()
                        interactionKey++
                    }
                }
            }
        }) {
            when {
                call -> RingingPage(displayOn)
                incoming != null -> key(alert) {
                    Box(Modifier.fillMaxSize().pointerInput(alert) {
                        var distance = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = {
                                if (kotlin.math.abs(distance) >= 42.dp.toPx()) {
                                    AodNotifications.dismiss(alert)
                                    AODService.getService()?.dismissAlertToScreenOff()
                                }
                            }
                        ) { change, delta ->
                            change.consume()
                            distance += delta
                        }
                    }) {
                        ArrivalPage(incoming, displayOn) { openStack ->
                            if (openStack) {
                                // Explicit "View stack": the one dismissal
                                // that stays on the AOD (notifications page).
                                viewStack = true
                                AodNotifications.dismiss(alert)
                            } else {
                                AodNotifications.dismiss(alert)
                                AODService.getService()?.dismissAlertToScreenOff()
                            }
                        }
                    }
                }
                else -> Column(Modifier.fillMaxSize().pointerInput(Unit) {
                    var lastTap = -1000L
                    detectTapGestures(onTap = {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastTap <= 700L) dismiss()
                        lastTap = now
                    })
                }) {
                    // The pager is absent during a takeover. Resolve its destination
                    // once when it appears so a suspended charger scroll cannot
                    // override an explicit View stack tap.
                    val target = remember(displayOn, plugged) {
                        if (!displayOn) 0 else aodLandingPage(
                            viewStack, plugged,
                            !viewStack && !plugged && musicFirstWhenPlaying && isMusicPlayingNow(context)
                        )
                    }
                    val pager = rememberPagerState(initialPage = target, pageCount = { 4 })
                    LaunchedEffect(displayOn, plugged) {
                        viewStack = false
                        Log.d("HKAOD", "AOD landing page=$target plugged=$plugged")
                        if (pager.currentPage != target) pager.scrollToPage(target)
                    }
                    // This effect leaves composition during alerts/calls. Only the
                    // charging page can outlive the timeout in charging-only mode.
                    val keepCharging = context.settings().keepChargingPage(plugged)
                    val action = idleAction(displayOn, isAlwaysOn, keepCharging, pager.currentPage)
                    LaunchedEffect(action, interactionKey, pager.isScrollInProgress) {
                        if (action == IdleAction.STAY || pager.isScrollInProgress) return@LaunchedEffect
                        delay(timeoutMs)
                        if (action == IdleAction.RETURN_TO_CHARGING) pager.scrollToPage(CHARGING_PAGE)
                        else timeout()
                    }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f)) { index ->
                        when (index) {
                            0 -> ClockPage()
                            1 -> MusicPage(displayOn && pager.currentPage == 1)
                            2 -> NotificationPage(notices.stack)
                            else -> ChargingPage(displayOn && pager.currentPage == CHARGING_PAGE)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Caption(value: String, color: Color = Color.White, align: String = "center") {
    Text(value, color = color, fontSize = textSize(12), letterSpacing = 2.sp,
        fontWeight = textWeight(FontWeight.Bold), textAlign = aodTextAlign(align))
}

@Composable
private fun MusicPage(visible: Boolean) {
    val context = LocalContext.current
    val prefs = context.settings()
    val info = prefs.getBoolean("ambient_media_intel", true)
    val controls = prefs.getBoolean("ambient_media_controls", true)
    val art = PageArt.Music.read(prefs)
    var session by remember { mutableStateOf<MediaController?>(null) }
    var track by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    val access = notificationListenerEnabled(context)
    LaunchedEffect(visible, access, info, controls) {
        if (!visible || !access || (!info && !controls)) return@LaunchedEffect
        val manager = context.getSystemService(MediaSessionManager::class.java)
        val component = ComponentName(context, AODService.AODNotificationListener::class.java)
        while (true) {
            val sessions = runCatching { manager?.getActiveSessions(component) }.getOrNull().orEmpty()
            val active = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: sessions.firstOrNull()
            val metadata = active?.metadata
            session = active
            playing = active?.playbackState?.state == PlaybackState.STATE_PLAYING
            track = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.description?.title?.toString().orEmpty()
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
            delay(1000L)
        }
    }
    var container by remember { mutableStateOf(IntSize.Zero) }
    val headingPos = AODPositions.read(prefs, "music_heading")
    val artPos = AODPositions.read(prefs, "music_art")
    val titlePos = AODPositions.read(prefs, "music_title")
    val artistPos = AODPositions.read(prefs, "music_artist")
    val controlsPos = AODPositions.read(prefs, "music_controls")
    Box(Modifier.fillMaxSize().onSizeChanged { container = it }) {
        if (headingPos.visible) {
            AODPlacedElement(headingPos, container) {
                Caption(if (playing) "NOW PLAYING" else "MUSIC", align = headingPos.align)
            }
        }
        if (artPos.visible) {
            AODPlacedElement(artPos, container) {
                AnimatedArt(art.res, playing && visible, Modifier.size(198.dp))
            }
        }
        if (titlePos.visible) {
            AODPlacedElement(titlePos, container) {
                val controller = session
                val text = when {
                    !info && !controls -> "Enable music in Display settings."
                    !access -> "Allow notification access in HK AOD to use the player."
                    controller == null -> "No active player"
                    !info || track.isBlank() -> if (playing) "Playing" else "Paused"
                    else -> track
                }
                Text(text, color = Color.White, fontWeight = textWeight(FontWeight.SemiBold), fontSize = textSize(22),
                    textAlign = aodTextAlign(titlePos.align), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 340.dp))
            }
        }
        if (artistPos.visible && info && artist.isNotBlank()) {
            AODPlacedElement(artistPos, container) {
                Text(artist, color = muted, textAlign = aodTextAlign(artistPos.align),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 340.dp))
            }
        }
        val controller = session
        if (controlsPos.visible && controls && controller != null) {
            AODPlacedElement(controlsPos, container) {
                AODMediaControlsRow(controller.transportControls, playing, if (info) track else "",
                    align = controlsPos.align,
                    modifier = Modifier.width(320.dp))
            }
        }
    }
}

@Composable
private fun ChargingPage(visible: Boolean) {
    val context = LocalContext.current
    val prefs = context.settings()
    val art = PageArt.Charging.read(prefs)
    val plugged by AODService.pluggedIn.collectAsState()
    var level by remember { mutableIntStateOf(0) }
    var rateText by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var eta by remember { mutableStateOf("") }
    val reader = remember { ChargingIntelReader() }
    LaunchedEffect(visible, plugged) {
        if (!visible) return@LaunchedEffect
        while (true) {
            try {
                val r = reader.read(context)
                level = r.levelPercent
                val showWatts = prefs.getBoolean("charging_show_watts", true)
                when {
                    r.isCharging -> {
                        rateText = when {
                            !r.hasCurrent -> ""
                            showWatts -> if (r.watts < -0.05f) "%+.1f W".format(r.watts)
                                else "%.1f W".format(r.watts)
                            else -> if (r.signedCurrentMa < -0.5f)
                                "%+.0f mA".format(r.signedCurrentMa)
                            else "%.0f mA".format(r.currentMa)
                        }
                        label = when {
                            r.isDrainingWhilePlugged -> "Charger not keeping up"
                            r.plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless Charging"
                            r.currentMa >= 5000f -> "Super Fast Charging"
                            r.currentMa >= 2500f -> "Fast Charging"
                            r.currentMa >= 1000f -> "Charging"
                            else -> "Slow Charging"
                        }
                        eta = when {
                            r.levelPercent >= 100 -> "Fully charged"
                            !r.hasCurrent || r.currentMa < 20f -> ""
                            r.chargeCounterUah <= 0L || r.levelPercent !in 1..99 -> ""
                            else -> {
                                val counter = r.chargeCounterUah
                                val remainingUah =
                                    (counter * 100L / r.levelPercent - counter).coerceAtLeast(0L)
                                if (remainingUah / 1000L > 20_000L) "" else {
                                    val hours = remainingUah.toFloat() / (r.currentMa * 1000f)
                                    val hh = hours.toInt()
                                    val mm = ((hours - hh) * 60).toInt()
                                    when {
                                        hours > 500f -> ""
                                        hh > 0 -> "${hh}h ${mm}m until full"
                                        mm > 0 -> "${mm}m until full"
                                        else -> ""
                                    }
                                }
                            }
                        }
                    }
                    r.isPlugged -> {
                        rateText = if (r.hasCurrent && r.signedWatts < -0.05f)
                            "%+.1f W".format(r.signedWatts) else ""
                        label = "Charger connected · not charging"
                        eta = ""
                    }
                    else -> {
                        rateText = ""
                        label = "On battery"
                        eta = BatteryDrainTracker.format(
                            BatteryDrainTracker.hoursLeft(context, r.levelPercent)
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w("HKAOD", "Charging page poll failed: ${e.message}")
            }
            delay(1000L)
        }
    }

    var container by remember { mutableStateOf(IntSize.Zero) }
    val headingPos = AODPositions.read(prefs, "charge_heading")
    val artPos = AODPositions.read(prefs, "charge_art")
    val intelPos = AODPositions.read(prefs, "charge_intel")
    Box(Modifier.fillMaxSize().onSizeChanged { container = it }) {
        if (headingPos.visible) {
            AODPlacedElement(headingPos, container) {
                Caption(if (plugged) "CHARGING" else "BATTERY", align = headingPos.align)
            }
        }
        if (artPos.visible) {
            AODPlacedElement(artPos, container) {
                AnimatedArt(art.res, plugged && visible, Modifier.size(198.dp))
            }
        }
        if (intelPos.visible) {
            AODPlacedElement(intelPos, container) {
                Column(
                    horizontalAlignment = aodAlignment(intelPos.align),
                    modifier = Modifier.widthIn(max = 320.dp)
                ) {
                    val primary = buildString {
                        append("$level%")
                        if (rateText.isNotEmpty()) append(" · $rateText")
                    }
                    Text(
                        primary, color = Color.White,
                        fontWeight = textWeight(FontWeight.SemiBold), fontSize = textSize(26),
                        textAlign = aodTextAlign(intelPos.align)
                    )
                    if (label.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            label, color = muted, fontSize = textSize(16),
                            textAlign = aodTextAlign(intelPos.align)
                        )
                    }
                    if (eta.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            eta, color = muted.copy(alpha = 0.7f), fontSize = textSize(13),
                            textAlign = aodTextAlign(intelPos.align)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(item: AodNotice, expanded: Boolean = false) {
    val prefs = LocalContext.current.settings()
    val details = prefs.getBoolean("show_notification_content", false) &&
        (item.title.isNotBlank() || item.body.isNotBlank())
    val time = remember(item.time) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.time)) }
    Surface(color = panel, border = thinLine, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Notifications, null, Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(item.app, Modifier.weight(1f), color = Color.White, fontWeight = textWeight(FontWeight.Medium),
                    fontSize = textSize(14), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, color = muted, fontSize = textSize(12))
            }
            if (details) {
                if (item.title.isNotEmpty()) Text(item.title, color = Color.White, fontSize = textSize(17),
                    fontWeight = textWeight(FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.body.isNotEmpty()) Text(item.body, color = muted,
                    maxLines = if (expanded) 7 else 3, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Content hidden", color = muted, fontSize = textSize(14))
            }
        }
    }
}

@Composable
private fun NotificationPage(stack: List<AodNotice>) {
    val context = LocalContext.current
    val prefs = context.settings()
    val enabled = prefs.getBoolean("ambient_notifications", true)
    val access = notificationListenerEnabled(context)
    val missed by AODService.missedCallAt.collectAsState()
    var showMissed by remember { mutableStateOf(false) }
    LaunchedEffect(missed) {
        val remaining = missed + 15 * 60_000L - System.currentTimeMillis()
        if (remaining > 0 && prefs.getBoolean("ambient_call_intel", true)) {
            showMissed = true
            delay(remaining)
        }
        showMissed = false
    }
    var container by remember { mutableStateOf(IntSize.Zero) }
    val headingPos = AODPositions.read(prefs, "notif_heading")
    val listPos = AODPositions.read(prefs, "notif_list")
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().onSizeChanged { container = it }) {
        if (headingPos.visible) {
            AODPlacedElement(headingPos, container) {
                Caption("NOTIFICATIONS", align = headingPos.align)
            }
        }
        if (listPos.visible) {
            AODPlacedElement(listPos, container) {
                val listWidth = with(density) {
                    if (container.width > 0) (container.width * 0.92f).toDp() else 320.dp
                }
                val listHeight = with(density) {
                    if (container.height > 0) (container.height * 0.62f).toDp() else 400.dp
                }
                LazyColumn(Modifier.width(listWidth).height(listHeight),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showMissed) item { Text("Missed call", color = Color.White) }
                    when {
                        !enabled -> item { Text("Notifications are off in Display settings.", color = muted) }
                        !access -> item { Text("Allow notification access in HK AOD.", color = muted) }
                        stack.isEmpty() -> item { Text("No new notifications", color = muted) }
                        else -> items(stack, key = { it.key }) { NoticeCard(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArrivalPage(item: AodNotice, displayOn: Boolean, close: (Boolean) -> Unit) {
    val prefs = LocalContext.current.settings()
    var container by remember { mutableStateOf(IntSize.Zero) }
    val headingPos = AODPositions.read(prefs, "alert_heading")
    val artPos = AODPositions.read(prefs, "alert_art")
    val cardPos = AODPositions.read(prefs, "alert_card")
    val actionsPos = AODPositions.read(prefs, "alert_actions")
    Box(Modifier.fillMaxSize().onSizeChanged { container = it }) {
        if (headingPos.visible) {
            AODPlacedElement(headingPos, container) {
                Caption("NEW NOTIFICATION", align = headingPos.align)
            }
        }
        if (artPos.visible) {
            AODPlacedElement(artPos, container) {
                AnimatedArt(R.raw.alert_letter, displayOn, Modifier.size(176.dp))
            }
        }
        if (cardPos.visible) {
            AODPlacedElement(cardPos, container) {
                Box(Modifier.width(320.dp)) { NoticeCard(item, expanded = true) }
            }
        }
        if (actionsPos.visible) {
            AODPlacedElement(actionsPos, container) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = when (actionsPos.align) {
                        "start" -> Arrangement.Start
                        "end" -> Arrangement.End
                        else -> Arrangement.Center
                    }) {
                    TextButton(onClick = { close(false) }) { Text("Close", color = muted) }
                    TextButton(onClick = { close(true) }) { Text("View stack", color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun RingingPage(displayOn: Boolean) {
    val context = LocalContext.current
    val canControl = context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) ==
        PackageManager.PERMISSION_GRANTED
    val prefs = context.settings()
    var container by remember { mutableStateOf(IntSize.Zero) }
    val headingPos = AODPositions.read(prefs, "call_heading")
    val artPos = AODPositions.read(prefs, "call_art")
    val controlsPos = AODPositions.read(prefs, "call_controls")
    Box(Modifier.fillMaxSize().onSizeChanged { container = it }) {
        if (headingPos.visible) {
            AODPlacedElement(headingPos, container) {
                Caption("INCOMING CALL", align = headingPos.align)
            }
        }
        if (artPos.visible) {
            AODPlacedElement(artPos, container) {
                AnimatedArt(R.raw.alert_ring, displayOn, Modifier.size(196.dp))
            }
        }
        if (controlsPos.visible) {
            AODPlacedElement(controlsPos, container) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (canControl) {
                        Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                            listOf(false, true).forEach { answer ->
                                val label = if (answer) "Answer" else "Decline"
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    OutlinedIconButton(
                                        onClick = { AODService.getService()?.respondToCall(answer) },
                                        modifier = Modifier.size(68.dp), shape = CircleShape,
                                        border = BorderStroke(if (answer) 2.dp else 1.dp, if (answer) Color.White else muted)
                                    ) {
                                        Icon(if (answer) Icons.Default.Call else Icons.Default.CallEnd, label,
                                            Modifier.size(30.dp), tint = Color.White)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(label, color = Color.White)
                                }
                            }
                        }
                    }
                    TextButton(onClick = { AODService.getService()?.usePhoneApp() }) {
                        Text("Use phone app", color = Color.White)
                    }
                }
            }
        }
    }
}
