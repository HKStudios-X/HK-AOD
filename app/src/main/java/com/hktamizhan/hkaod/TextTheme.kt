package com.hktamizhan.hkaod

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal const val SYSTEM_FACE = "system"
internal const val CUSTOM_FACE = "custom"

internal data class Face(val id: String, val name: String, val family: FontFamily)
internal data class TextSelection(val profile: TextProfile, val face: Face, val custom: Face?)

private val bundledFaces by lazy {
    listOf(Face(SYSTEM_FACE, "System default", FontFamily.Default)) +
        ClockStyle.entries.map { Face(it.name, it.label, it.family) }
}

internal fun TextSelection.options(): List<Face> =
    if (custom == null) bundledFaces else listOf(custom) + bundledFaces

private fun Context.fontDirectory() = File(filesDir, "typography")

private fun Context.importedFile(target: TextTarget): File? {
    val name = settings().getString("${target.prefix}_file", null) ?: return null
    if (File(name).name != name || !name.startsWith(target.prefix + "_")) return null
    return File(fontDirectory(), name)
}

internal suspend fun importTextFont(context: Context, target: TextTarget, uri: Uri): Boolean =
    withContext(Dispatchers.IO) {
        var candidate: File? = null
        try {
            val name = queryDisplayName(context, uri) ?: return@withContext false
            require(name.substringAfterLast('.').lowercase() in setOf("ttf", "otf"))
            val dir = context.fontDirectory()
            check(dir.isDirectory || dir.mkdirs())
            val file = File.createTempFile(target.prefix + "_", ".font", dir)
            candidate = file
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            // Build before replacing the active file. Typeface.createFromFile can silently
            // return a fallback, whereas Builder.build returns null for an invalid font.
            checkNotNull(android.graphics.Typeface.Builder(file).build())
            FontFamily(Font(file))
            val old = context.importedFile(target)
            val key = target.prefix
            context.settings().edit()
                .putString("${key}_file", file.name)
                .putString("${key}_name", name.substringBeforeLast('.'))
                .putString("${key}_face", CUSTOM_FACE)
                .apply()
            candidate = null
            old?.delete()
            true
        } catch (_: Exception) {
            false
        } finally {
            candidate?.delete()
        }
    }

@Composable
internal fun rememberTextSelection(target: TextTarget): TextSelection {
    val context = LocalContext.current
    val prefs = context.settings()
    val key = target.prefix
    var revision by remember(target) { mutableIntStateOf(0) }
    DisposableEffect(prefs, target) {
        val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
            if (changed == null || changed.startsWith("${key}_")) revision++
        }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    val file = remember(target, revision) { context.importedFile(target) }
    val custom = remember(file) {
        file?.takeIf { it.isFile }?.let {
            runCatching {
                Face(CUSTOM_FACE, prefs.getString("${key}_name", null) ?: "Imported font", FontFamily(Font(it)))
            }.getOrNull()
        }
    }
    return remember(target, revision, custom) {
        val faces = if (custom == null) bundledFaces else bundledFaces + custom
        val profile = TextProfile.restore(target,
            prefs.getString("${key}_face", null), prefs.getInt("${key}_scale", 100),
            prefs.getString("${key}_weight", null), faces.map { it.id }.toSet()
        )
        TextSelection(profile, faces.first { it.id == profile.face }, custom)
    }
}

private val LocalProfile = compositionLocalOf { TextProfile(SYSTEM_FACE) }

private fun TextProfile.weightFor(original: FontWeight?) = when (weight) {
    TextWeight.AUTO -> original
    TextWeight.REGULAR -> FontWeight.Normal
    TextWeight.BOLD -> FontWeight.Bold
}

@Composable
internal fun textSize(base: Int) = (base * LocalProfile.current.scale).sp

@Composable
internal fun textWeight(base: FontWeight) = LocalProfile.current.weightFor(base) ?: base

private fun TextSelection.typography(): Typography {
    val base = Typography()
    fun style(value: TextStyle) = value.copy(
        fontFamily = face.family,
        fontWeight = profile.weightFor(value.fontWeight),
        fontSize = value.fontSize * profile.scale,
        lineHeight = value.lineHeight * profile.scale
    )
    return Typography(
        displayLarge = style(base.displayLarge), displayMedium = style(base.displayMedium),
        displaySmall = style(base.displaySmall), headlineLarge = style(base.headlineLarge),
        headlineMedium = style(base.headlineMedium), headlineSmall = style(base.headlineSmall),
        titleLarge = style(base.titleLarge), titleMedium = style(base.titleMedium),
        titleSmall = style(base.titleSmall), bodyLarge = style(base.bodyLarge),
        bodyMedium = style(base.bodyMedium), bodySmall = style(base.bodySmall),
        labelLarge = style(base.labelLarge), labelMedium = style(base.labelMedium),
        labelSmall = style(base.labelSmall)
    )
}

@Composable
internal fun TextTheme(
    target: TextTarget,
    colors: androidx.compose.material3.ColorScheme = MaterialTheme.colorScheme,
    content: @Composable () -> Unit
) {
    val selected = rememberTextSelection(target)
    val typography = remember(selected) { selected.typography() }
    CompositionLocalProvider(LocalProfile provides selected.profile) {
        MaterialTheme(colorScheme = colors, typography = typography, content = content)
    }
}
