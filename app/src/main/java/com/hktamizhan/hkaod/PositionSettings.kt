package com.hktamizhan.hkaod

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun PositionSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(AODPositions.PREFS_NAME, Context.MODE_PRIVATE) }

    var positions by remember {
        mutableStateOf(AODPositions.AllElements.associateWith { AODPositions.read(prefs, it) })
    }
    var selectedPage by remember { mutableStateOf(AODPositions.Pages.first().id) }
    var selected by remember { mutableStateOf(AODPositions.Elements.first()) }
    var previewTime by remember { mutableStateOf("12:00") }

    LaunchedEffect(Unit) {
        val use24 = prefs.getBoolean("time_format_24", false)
        val fmt = SimpleDateFormat(if (use24) "HH:mm" else "hh:mm", Locale.getDefault())
        while (true) {
            previewTime = fmt.format(Calendar.getInstance().time)
            delay(1000L)
        }
    }

    fun update(element: String, persist: Boolean = true, transform: (AODPosition) -> AODPosition) {
        val current = positions[element] ?: return
        val updated = AODPositions.normalized(transform(current))
        positions = positions + (element to updated)
        // Dragging emits dozens of updates per second — persist those only on
        // drag end to avoid hammering SharedPreferences.
        if (persist) AODPositions.save(prefs, element, updated)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
            }
            Text(
                "AOD page layout",
                color = Color.White,
                fontSize = textSize(20),
                fontWeight = textWeight(FontWeight.Medium),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = {
                val pageElements = AODPositions.elementsForPage(selectedPage)
                pageElements.forEach { AODPositions.save(prefs, it, AODPositions.Defaults.getValue(it)) }
                positions = positions + pageElements.associateWith { AODPositions.Defaults.getValue(it) }
            }) {
                Text("Reset page", color = HKAOD_Red, fontSize = textSize(14))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AODPositions.Pages.forEach { page ->
                FilterChip(
                    selected = page.id == selectedPage,
                    onClick = {
                        selectedPage = page.id
                        selected = page.elements.first()
                    },
                    label = { Text(page.title) }
                )
            }
        }

        TextTheme(TextTarget.AOD) {
            PreviewBox(
                modifier = Modifier.weight(1f),
                positions = positions,
                elements = AODPositions.elementsForPage(selectedPage),
                selected = selected,
                previewTime = previewTime,
                onElementDrag = { element, x, y ->
                    update(element, persist = false) { it.copy(x = x, y = y) }
                },
                onElementDragEnd = { element ->
                    positions[element]?.let { AODPositions.save(prefs, element, it) }
                }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        PositionControlsPanel(
            positions = positions,
            elements = AODPositions.elementsForPage(selectedPage),
            selected = selected,
            onSelect = { selected = it },
            onScaleChange = { element, scale -> update(element) { it.copy(scale = scale) } },
            onVisibleChange = { element, visible -> update(element) { it.copy(visible = visible) } },
            onAlignChange = { element, align -> update(element) { it.copy(align = align) } },
            onResetElement = { element ->
                val def = AODPositions.Defaults[element]
                if (def != null) update(element) { def.copy() }
            }
        )
    }
}

@Composable
private fun PreviewBox(
    modifier: Modifier = Modifier,
    positions: Map<String, AODPosition>,
    elements: List<String>,
    selected: String,
    previewTime: String,
    onElementDrag: (String, Float, Float) -> Unit,
    onElementDragEnd: (String) -> Unit
) {
    var container by remember { mutableStateOf(IntSize.Zero) }
    var snapX by remember { mutableStateOf(false) }
    var snapY by remember { mutableStateOf(false) }

    // Match the real device's aspect ratio so fractions map 1:1 to the AOD screen.
    val config = LocalConfiguration.current
    val deviceRatio = config.screenHeightDp.toFloat() / config.screenWidthDp.toFloat()

    // Measure the available area on a plain Box so the phone frame below can be
    // fitted to the device aspect ratio (no BoxWithConstraints needed).
    var parentPx by remember { mutableStateOf(IntSize(360, 720)) }
    val density = LocalDensity.current
    val (parentWdp, parentHdp) = with(density) {
        parentPx.width.toDp() to parentPx.height.toDp()
    }
    val phoneW = minOf(parentWdp, parentHdp / deviceRatio)
    val phoneH = phoneW * deviceRatio

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .onSizeChanged { parentPx = it }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = phoneW, height = phoneH)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF0A0A0A))
                .border(1.dp, Color.White.copy(0.15f), RoundedCornerShape(24.dp))
                .onSizeChanged { container = it }
        ) {
            Text(
                "Drag elements to position them",
                color = Color.White.copy(0.22f),
                fontSize = textSize(11),
                modifier = Modifier.align(Alignment.Center)
            )

            elements.forEach { element ->
                val pos = positions[element] ?: return@forEach
                if (pos.visible) {
                    DraggablePreviewElement(
                        element = element,
                        pos = pos,
                        containerPx = container,
                        isSelected = element == selected,
                        previewTime = previewTime,
                        onDrag = { x, y, sx, sy ->
                            snapX = sx
                            snapY = sy
                            onElementDrag(element, x, y)
                        },
                        onDragEnd = {
                            snapX = false
                            snapY = false
                            onElementDragEnd(element)
                        }
                    )
                }
            }

            // Center snap guides (shown while snapping to the axis).
            if (snapX) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(1.5.dp)
                        .fillMaxHeight()
                        .background(HKAOD_Red.copy(alpha = 0.85f))
                )
            }
            if (snapY) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .height(1.5.dp)
                        .fillMaxWidth()
                        .background(HKAOD_Red.copy(alpha = 0.85f))
                )
            }
        }
    }
}

@Composable
private fun DraggablePreviewElement(
    element: String,
    pos: AODPosition,
    containerPx: IntSize,
    isSelected: Boolean,
    previewTime: String,
    onDrag: (Float, Float, Boolean, Boolean) -> Unit,
    onDragEnd: () -> Unit
) {
    val currentPos by rememberUpdatedState(pos)
    val widthPx  by rememberUpdatedState(containerPx.width.coerceAtLeast(1))
    val heightPx by rememberUpdatedState(containerPx.height.coerceAtLeast(1))
    var elemSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .wrapContentSize()
            .onSizeChanged { elemSize = it }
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
            .pointerInput(element) {
                lateinit var x: DragAxis
                lateinit var y: DragAxis
                detectDragGestures(
                    onDragStart = {
                        x = DragAxis(currentPos.x, widthPx)
                        y = DragAxis(currentPos.y, heightPx)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        // Pointer deltas are local to the scaled preview element.
                        val newX = x.move(dragAmount.x * currentPos.scale)
                        val newY = y.move(dragAmount.y * currentPos.scale)
                        onDrag(newX, newY, x.snapped, y.snapped)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() }
                )
            }
    ) {
        PreviewElementContent(element, previewTime, pos.align)

        if (isSelected) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(1.5.dp, HKAOD_Red, RoundedCornerShape(6.dp))
            )
        }
    }
}

@Composable
private fun PreviewElementContent(element: String, previewTime: String, align: String) {
    val textAlign = aodTextAlign(align)
    val hAlignment = when (align) {
        "start" -> Arrangement.Start
        "end"   -> Arrangement.End
        else    -> Arrangement.Center
    }

    when (element) {
        "clock" -> Text(
            text = previewTime,
            color = Color.White,
            fontFamily = ClockStyleRepository.effectiveFontFamily(ClockStyleRepository.style.collectAsState().value),
            fontSize = 72.sp,
            fontWeight = FontWeight.Thin,
            letterSpacing = 4.sp
        )
        "date" -> Text(
            text = "Mon, 09 September",
            color = Color.White,
            fontSize = textSize(15),
            fontWeight = textWeight(FontWeight.Bold)
        )
        "music_heading", "notif_heading", "alert_heading", "call_heading", "charge_heading" -> Text(
            text = when (element) {
                "music_heading" -> "NOW PLAYING"
                "notif_heading" -> "NOTIFICATIONS"
                "alert_heading" -> "NEW NOTIFICATION"
                "charge_heading" -> "CHARGING"
                else -> "INCOMING CALL"
            },
            color = Color.White,
            fontSize = textSize(12),
            letterSpacing = 2.sp,
            fontWeight = textWeight(FontWeight.Bold),
            textAlign = textAlign
        )
        "music_art", "alert_art", "call_art", "charge_art" -> Box(
            modifier = Modifier
                .size(120.dp)
                .border(1.dp, Color.White.copy(0.5f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                when (element) {
                    "music_art" -> Icons.Default.MusicNote
                    "alert_art" -> Icons.Default.Mail
                    "charge_art" -> Icons.Default.BatteryChargingFull
                    else -> Icons.Default.Call
                },
                null, tint = Color.White, modifier = Modifier.size(48.dp)
            )
        }
        "music_title" -> Text(
            "Track title", color = Color.White,
            fontSize = textSize(22), fontWeight = textWeight(FontWeight.SemiBold),
            textAlign = textAlign, maxLines = 2
        )
        "music_artist" -> Text(
            "Artist name", color = Color.White.copy(0.65f),
            fontSize = textSize(15), textAlign = textAlign, maxLines = 2
        )
        "music_controls" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = hAlignment) {
                Icon(Icons.Default.SkipPrevious, null, tint = Color.White.copy(0.8f), modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(24.dp))
                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(24.dp))
                Icon(Icons.Default.SkipNext, null, tint = Color.White.copy(0.8f), modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(8.dp))
            Icon(Icons.Default.VolumeUp, null, tint = Color.White.copy(0.8f), modifier = Modifier.size(28.dp))
        }
        "notif_list" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) {
                Column(
                    Modifier.width(220.dp).border(1.dp, Color.White.copy(0.4f), RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Text("App name", color = Color.White, fontSize = textSize(13),
                        fontWeight = textWeight(FontWeight.Medium))
                    Text("Content hidden", color = Color.White.copy(0.6f), fontSize = textSize(12))
                }
            }
        }
        "alert_card" -> Column(
            Modifier.width(220.dp).border(1.dp, Color.White.copy(0.4f), RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("App name", color = Color.White, fontSize = textSize(14),
                fontWeight = textWeight(FontWeight.Medium))
            Text("Content hidden", color = Color.White.copy(0.6f), fontSize = textSize(13))
        }
        "alert_actions" -> Row(horizontalArrangement = hAlignment) {
            Text("Close", color = Color.White.copy(0.65f), fontSize = textSize(14))
            Spacer(Modifier.width(24.dp))
            Text("View stack", color = Color.White, fontSize = textSize(14))
        }
        "call_controls" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                listOf(Icons.Default.CallEnd to "Decline", Icons.Default.Call to "Answer").forEach { (icon, label) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(56.dp).border(1.dp, Color.White.copy(0.6f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(26.dp)) }
                        Spacer(Modifier.height(6.dp))
                        Text(label, color = Color.White, fontSize = textSize(12))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Use phone app", color = Color.White, fontSize = textSize(13))
        }
        else -> Column(
            modifier = Modifier.width(IntrinsicSize.Min),
            horizontalAlignment = when (align) {
                "start" -> Alignment.Start
                "end"   -> Alignment.End
                else    -> Alignment.CenterHorizontally
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = hAlignment,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.BatteryFull, null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(
                    "85% · Charging",
                    color = Color.White,
                    fontSize = textSize(13),
                    fontWeight = textWeight(FontWeight.Medium)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "32 min until full",
                color = Color.White.copy(0.7f),
                fontSize = textSize(15),
                modifier = Modifier.fillMaxWidth(),
                textAlign = textAlign
            )
        }
    }
}

@Composable
private fun PositionControlsPanel(
    positions: Map<String, AODPosition>,
    elements: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onScaleChange: (String, Float) -> Unit,
    onVisibleChange: (String, Boolean) -> Unit,
    onAlignChange: (String, String) -> Unit,
    onResetElement: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            elements.forEach { element ->
                val pos = positions[element] ?: return@forEach
                ElementChip(
                    label = elementLabel(element),
                    selected = element == selected,
                    visible = pos.visible,
                    onClick = { onSelect(element) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val selPos = positions[selected] ?: return
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Scale ${String.format(Locale.US, "%.1f", selPos.scale)}x",
                color = Color.White,
                fontSize = textSize(13),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { onResetElement(selected) }) {
                Text("Reset", color = HKAOD_Red, fontSize = textSize(13))
            }
        }
        Slider(
            value = selPos.scale,
            onValueChange = { onScaleChange(selected, it) },
            valueRange = 0.4f..2.5f,
            colors = SliderDefaults.colors(
                thumbColor = HKAOD_Red,
                activeTrackColor = HKAOD_Red,
                inactiveTrackColor = Color.White.copy(0.2f)
            )
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Alignment",
                color = Color.White.copy(0.7f),
                fontSize = textSize(13),
                modifier = Modifier.weight(1f)
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AODPositions.Alignments.forEach { align ->
                    AlignChip(
                        label = when (align) {
                            "start" -> "Left"
                            "end"   -> "Right"
                            else    -> "Center"
                        },
                        selected = selPos.align == align,
                        onClick = { onAlignChange(selected, align) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Show on AOD",
                color = Color.White,
                fontSize = textSize(14),
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = selPos.visible,
                onCheckedChange = { onVisibleChange(selected, it) }
            )
        }
    }
}

@Composable
private fun AlignChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected, onClick, label = { Text(label) })
}

@Composable
private fun ElementChip(label: String, selected: Boolean, visible: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected, onClick, label = { Text(label) },
        leadingIcon = if (visible) null else {
            { Icon(Icons.Default.VisibilityOff, "Hidden", Modifier.size(16.dp)) }
        }
    )
}

private fun elementLabel(element: String): String = AODPositions.labelFor(element)
