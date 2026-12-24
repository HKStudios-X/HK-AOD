package com.hktamizhan.hkaod

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TypographySettings() {
    val context = LocalContext.current
    val prefs = context.settings()
    val scope = rememberCoroutineScope()
    var target by rememberSaveable { mutableStateOf(TextTarget.APP) }
    var importTarget by rememberSaveable { mutableStateOf(TextTarget.APP) }
    val selected = rememberTextSelection(target)
    val profile = selected.profile
    val key = target.prefix
    var picker by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val openFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            val success = importTextFont(context.applicationContext, importTarget, uri)
            importing = false
            if (!success) Toast.makeText(context, "Choose a valid TTF or OTF file.", Toast.LENGTH_LONG).show()
        }
    }
    SettingsPage {
        TabRow(selectedTabIndex = target.ordinal, containerColor = Color.Transparent) {
            TextTarget.entries.forEach { item ->
                Tab(selected = target == item, onClick = { target = item },
                    text = { Text(if (item == TextTarget.APP) "App text" else "AOD text") })
            }
        }
        TypographyPreview(target)
        Detail(if (target == TextTarget.APP) "Applies to menus, settings and app pages."
            else "Applies to the date, charging info, music, notifications and calls. Clock digits have separate controls.")
        Group {
            SettingRow(Icons.Default.TextFields, "Font", selected.face.name) { picker = true }
            RangeSetting("Text size", "${profile.percent}%", profile.percent.toFloat(), 85f..125f, 7) {
                prefs.edit().putInt("${key}_scale", (it / 5f).roundToInt() * 5).apply()
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("Weight", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextWeight.entries.forEach { choice ->
                        FilterChip(selected = profile.weight == choice,
                            onClick = { prefs.edit().putString("${key}_weight", choice.name).apply() },
                            label = { Text(choice.label) })
                    }
                }
                Detail("Auto keeps the original emphasis on headings and labels.")
            }
        }
        Group {
            SettingRow(Icons.Default.FileUpload, if (importing) "Importing…" else "Import font",
                "Choose a TTF or OTF file for ${target.label} text.") {
                if (!importing) {
                    importTarget = target
                    openFont.launch(arrayOf("*/*"))
                }
            }
        }
        TextButton(onClick = {
            prefs.edit().remove("${key}_face").remove("${key}_scale").remove("${key}_weight").apply()
        }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Icon(Icons.Default.RestartAlt, null)
            Spacer(Modifier.width(8.dp))
            // The reset action stays readable even with a decorative font selected.
            Text("Reset ${target.label} text", fontFamily = FontFamily.Default, fontSize = 15.sp)
        }
    }
    if (picker) ModalBottomSheet(onDismissRequest = { picker = false }) {
        Text("Choose a font", Modifier.padding(horizontal = 22.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp)) {
            items(selected.options(), key = { it.id }) { face ->
                Row(Modifier.fillMaxWidth().clickable {
                    prefs.edit().putString("${key}_face", face.id).apply()
                    picker = false
                }.padding(horizontal = 22.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Aa 09", Modifier.width(96.dp), fontSize = 21.sp, fontFamily = face.family,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(face.name, Modifier.weight(1f), fontFamily = FontFamily.Default,
                        fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    RadioButton(selected = profile.face == face.id, onClick = null)
                }
            }
        }
    }
}

@Composable
private fun TypographyPreview(target: TextTarget) {
    val aod = target == TextTarget.AOD
    TextTheme(target) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
            color = if (aod) Color.Black else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (aod) Color.White else MaterialTheme.colorScheme.onSecondaryContainer) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (aod) "NOW PLAYING" else "HK AOD", style = MaterialTheme.typography.labelLarge)
                Text(if (aod) "Midnight drive" else "Display settings", style = MaterialTheme.typography.headlineSmall)
                Text(if (aod) "85%  ·  32 min until full" else "Choose your clock and layout.",
                    style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
