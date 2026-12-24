package com.hktamizhan.hkaod

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private fun devAppVersion(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
} catch (_: Exception) {
    "1.0"
}

private fun openStoreListing(context: Context) {
    val pkg = context.packageName
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) { }
    }
}

@Composable
internal fun AboutScreen(onProfile: () -> Unit) {
    val context = LocalContext.current
    SettingsPage {
        Group {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("HK AOD", style = MaterialTheme.typography.headlineMedium)
                Text("Version ${devAppVersion(context)}", color = MaterialTheme.colorScheme.primary)
                Detail("An always-on display for Android. Choose your clock, arrange notifications and media controls, and wake the display with a lift, shake or wave.")
            }
        }
        SectionLabel("HK Tamizhan")
        Group {
            SettingRow(Icons.Default.Person, "About me", "Harish · Developer", onClick = onProfile)
            SettingRow(Icons.Default.Star, "Rate HK AOD", "Google Play") { openStoreListing(context) }
        }
    }
}

@Composable
internal fun DevProfileScreen() {
    SettingsPage {
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(R.drawable.hkdevpic), "Harish",
                Modifier.size(124.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            Text("Harish", style = MaterialTheme.typography.headlineLarge)
            Text("Developer · HK Tamizhan", color = MaterialTheme.colorScheme.primary)
        }
        Group {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Hi, I’m Harish.", style = MaterialTheme.typography.titleLarge)
                Text("I design and build HK AOD for Android. I want a glance at your phone to be enough to check the time, see a message or find out what’s playing.")
                Text("I built the clock styles and layout controls so you can choose what belongs on your lock screen, right down to the font and position of each element.")
                HorizontalDivider()
                Detail("Built with Kotlin and Jetpack Compose")
            }
        }
        Text("Thanks for using HK AOD.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium)
    }
}
