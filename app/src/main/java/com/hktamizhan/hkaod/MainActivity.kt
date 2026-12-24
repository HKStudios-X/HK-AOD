package com.hktamizhan.hkaod

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

val HKAOD_Red = Color(0xFFFFB3A8)
private val palette = darkColorScheme(
    primary = HKAOD_Red, onPrimary = Color(0xFF561E17),
    primaryContainer = Color(0xFF71372F), onPrimaryContainer = Color(0xFFFFDAD4),
    secondary = Color(0xFFE5BDB6), onSecondary = Color(0xFF442924),
    secondaryContainer = Color(0xFF583D39), onSecondaryContainer = Color(0xFFFFDAD4),
    tertiary = Color(0xFFB3DCCB), onTertiary = Color(0xFF15382D),
    background = Color(0xFF151313), onBackground = Color(0xFFF2E7E4),
    surface = Color(0xFF1D1919), onSurface = Color(0xFFF2E7E4),
    surfaceVariant = Color(0xFF302A2A), onSurfaceVariant = Color(0xFFD6C3BF),
    outline = Color(0xFFAA938E), outlineVariant = Color(0xFF514341)
)

internal fun Context.settings() = getSharedPreferences("HKAOD_PREFS", Context.MODE_PRIVATE)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        ClockStyleRepository.loadFromPrefs(this)
        setContent {
            TextTheme(TextTarget.APP, palette) {
                var firstTime by remember { mutableStateOf(settings().getBoolean("isFirstTime", true)) }
                if (firstTime) {
                    Surface(Modifier.fillMaxSize(), color = palette.background) {
                        Box(Modifier.safeDrawingPadding()) {
                            SetupScreen {
                                settings().edit().putBoolean("isFirstTime", false).apply()
                                firstTime = false
                            }
                        }
                    }
                } else {
                    Dashboard()
                }
            }
        }
    }
}

private enum class Tab(val title: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Display("Display", Icons.Default.WatchLater),
    Motion("Motion", Icons.Default.Sensors),
    About("About", Icons.Default.Info)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dashboard() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: Tab.Home.title
    val isTab = Tab.entries.any { it.title == route }
    fun openTab(tab: Tab) {
        nav.navigate(tab.title) {
            popUpTo(Tab.Home.title) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    Scaffold(
        topBar = {
            if (route != "positions") {
                TopAppBar(
                    title = {
                        Text(when (route) {
                            "Home" -> "HK AOD"
                            "setup" -> "App access"
                            "profile" -> "About me"
                            "typography" -> "Global typography"
                            else -> route
                        }, fontWeight = textWeight(FontWeight.SemiBold), maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    },
                    navigationIcon = {
                        if (!isTab) IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    },
                    actions = {
                        if (isTab) IconButton(onClick = { nav.navigate("setup") }) {
                            Icon(Icons.Default.Settings, "App access")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = palette.background)
                )
            }
        },
        bottomBar = {
            if (isTab) NavigationBar(tonalElevation = 0.dp) {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = route == tab.title,
                        onClick = { if (route != tab.title) openTab(tab) },
                        icon = { Icon(tab.icon, null) },
                        label = { Text(tab.title) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(nav, Tab.Home.title, Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable(Tab.Home.title) {
                HomeScreen({ openTab(Tab.Display) }, { openTab(Tab.Motion) }, { nav.navigate("setup") })
            }
            composable(Tab.Display.title) {
                DisplaySettings(onPositions = { nav.navigate("positions") },
                    onTypography = { nav.navigate("typography") })
            }
            composable("typography") { TypographySettings() }
            composable(Tab.Motion.title) { MotionSettings { nav.navigate("setup") } }
            composable(Tab.About.title) { AboutScreen { nav.navigate("profile") } }
            composable("profile") { DevProfileScreen() }
            composable("setup") { SetupScreen() }
            composable("positions") { PositionSettingsScreen { nav.popBackStack() } }
        }
    }
}

@Composable
internal fun SettingsPage(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content
        )
    }
}

@Composable
internal fun Group(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = palette.surfaceVariant) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

@Composable
internal fun SectionLabel(label: String) {
    Text(label, Modifier.padding(start = 6.dp, top = 6.dp), style = MaterialTheme.typography.titleSmall,
        color = palette.primary)
}

@Composable
internal fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant)
}

@Composable
internal fun SettingRow(
    icon: ImageVector, title: String, detail: String? = null, granted: Boolean = false,
    onClick: () -> Unit
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = palette.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            detail?.let { Detail(it) }
        }
        if (granted) Icon(Icons.Default.CheckCircle, "Enabled", tint = palette.tertiary)
        else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = palette.onSurfaceVariant)
    }
}

@Composable
internal fun Toggle(
    key: String, label: String, detail: String? = null,
    default: Boolean = false, onToggle: (Boolean) -> Unit = {}
) {
    val prefs = LocalContext.current.settings()
    var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch) {
        checked = it
        prefs.edit().putBoolean(key, it).apply()
        onToggle(it)
    }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            detail?.let { Detail(it) }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun RangeSetting(
    label: String, valueLabel: String, value: Float, range: ClosedFloatingPointRange<Float>,
    steps: Int, onChange: (Float) -> Unit
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(valueLabel, color = palette.primary, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value, onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun HomeScreen(display: () -> Unit, motion: () -> Unit, setup: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.settings()
    val status = serviceStatus()
    var ambient by remember { mutableStateOf(prefs.getBoolean("ambient_enabled", false)) }
    val gestures = listOfNotNull(
        "Lift".takeIf { prefs.getBoolean("lift_enabled", false) },
        "Shake".takeIf { prefs.getBoolean("shake_enabled", false) },
        "Wave".takeIf { prefs.getBoolean("wave_enabled", false) }
    )
    val style by ClockStyleRepository.style.collectAsState()
    val font = ClockStyleRepository.effectiveFontFamily(style)
    val timeFormat = remember { DateTimeFormatter.ofPattern(if (prefs.getBoolean("time_format_24", false)) "HH:mm" else "hh:mm") }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEE, MMM d") }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    SettingsPage {
        Card(onClick = display, shape = RoundedCornerShape(32.dp)) {
            Box(Modifier.fillMaxWidth().height(220.dp).background(
                Brush.linearGradient(listOf(Color(0xFF532B29), Color(0xFF271C1E), Color(0xFF181515)))
            )) {
                Canvas(Modifier.matchParentSize()) {
                    val center = Offset(size.width * 0.92f, size.height * 0.73f)
                    for (i in 0..6) drawCircle(palette.primary.copy(alpha = 0.12f),
                        size.height * (0.29f + i * 0.105f), center,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dateFormat.format(now), color = palette.primary, style = MaterialTheme.typography.labelLarge)
                    Text(timeFormat.format(now), fontFamily = font, fontSize = 56.sp, fontWeight = FontWeight.Normal,
                        lineHeight = 76.sp, color = Color.White, maxLines = 1)
                }
                Icon(Icons.Default.Edit, "Customize display", Modifier.align(Alignment.BottomEnd).padding(20.dp),
                    tint = palette.primary)
            }
        }
        Group {
            Toggle("ambient_enabled", "Always-on display", "Keep the clock visible while locked.") { ambient = it }
            SettingRow(Icons.Default.Sensors, "Wake gestures",
                gestures.joinToString("  ·  ").ifEmpty { if (ambient) "Off" else "Choose lift, shake or wave" }, onClick = motion)
        }
        SectionLabel("Setup")
        Group {
            SettingRow(Icons.Default.AccessibilityNew, "App access",
                status.description, status == ServiceStatus.CONNECTED, setup)
            SettingRow(Icons.Default.Tune, "Display settings", "Clock, layout and notifications", onClick = display)
        }
    }
}
