package com.hktamizhan.hkaod

import android.content.SharedPreferences
import kotlin.math.abs

/**
 * Layout description of one AOD element.
 * [x] and [y] are fractions (0..1) of the AOD area and position the element's
 * CENTER (scaling pivots about the centre, so it never drifts).
 * [align] only controls the text alignment inside the element
 * ("start" = left, "center", "end" = right).
 * [scale] is a free multiplier (0.4..2.5). [visible] toggles it.
 */
data class AODPosition(
    val x: Float,
    val y: Float,
    val scale: Float,
    val visible: Boolean,
    val align: String = "center"
)

/** Keep the unsnapped coordinate so a slow drag can leave the centre guide. */
internal class DragAxis(start: Float, private val extentPx: Int) {
    private var raw = start
    val snapped get() = abs(raw - 0.5f) * extentPx < 10f

    fun move(deltaPx: Float): Float {
        raw = (raw + deltaPx / extentPx).coerceIn(0f, 1f)
        return if (snapped) 0.5f else raw
    }
}

/** One AOD screen whose elements can be positioned independently. */
data class AODPositionPage(val id: String, val title: String, val elements: List<String>)

object AODPositions {
    const val PREFS_NAME = "HKAOD_PREFS"

    /** Legacy clock-page elements; kept so saved clock positions stay compatible. */
    val Elements = listOf("clock", "date", "charging")

    val Pages = listOf(
        AODPositionPage("clock", "Clock", Elements),
        AODPositionPage(
            "music", "Music",
            listOf("music_heading", "music_art", "music_title", "music_artist", "music_controls")
        ),
        AODPositionPage(
            "notifications", "Notifications",
            listOf("notif_heading", "notif_list")
        ),
        AODPositionPage(
            "incoming_notification", "New notification",
            listOf("alert_heading", "alert_art", "alert_card", "alert_actions")
        ),
        AODPositionPage(
            "incoming_call", "Incoming call",
            listOf("call_heading", "call_art", "call_controls")
        ),
        AODPositionPage(
            "charging_page", "Charging",
            listOf("charge_heading", "charge_art", "charge_intel")
        ),
    )

    val AllElements: List<String> = Pages.flatMap { it.elements }.distinct()

    fun elementsForPage(pageId: String): List<String> =
        Pages.firstOrNull { it.id == pageId }?.elements ?: Elements

    val ElementLabels = mapOf(
        "clock" to "Clock",
        "date" to "Date",
        "charging" to "Charging",
        "music_heading" to "Heading",
        "music_art" to "Animation",
        "music_title" to "Track title",
        "music_artist" to "Artist",
        "music_controls" to "Controls",
        "notif_heading" to "Heading",
        "notif_list" to "Notification list",
        "alert_heading" to "Heading",
        "alert_art" to "Animation",
        "alert_card" to "Card",
        "alert_actions" to "Actions",
        "call_heading" to "Heading",
        "call_art" to "Animation",
        "call_controls" to "Call controls",
        "charge_heading" to "Heading",
        "charge_art" to "Animation",
        "charge_intel" to "Battery intel",
    )

    fun labelFor(element: String): String = ElementLabels[element] ?: element

    val Alignments = listOf("start", "center", "end")

    val Defaults = mapOf(
        // y is the CENTRE of the element as a fraction of the screen, so a
        // value of 0 would draw half of the element above the top edge.
        "clock"         to AODPosition(0.5f, 0.35f, 1f, true, "center"),
        "date"          to AODPosition(0.5f, 0.46f, 1f, true, "center"),
        "charging"      to AODPosition(0.5f, 0.72f, 1f, true, "center"),
        // Music (approximates the previous centred stack).
        "music_heading" to AODPosition(0.5f, 0.20f, 1f, true, "center"),
        "music_art"     to AODPosition(0.5f, 0.38f, 1f, true, "center"),
        "music_title"   to AODPosition(0.5f, 0.60f, 1f, true, "center"),
        "music_artist"  to AODPosition(0.5f, 0.65f, 1f, true, "center"),
        "music_controls" to AODPosition(0.5f, 0.78f, 1f, true, "center"),
        // Notifications stack.
        "notif_heading" to AODPosition(0.5f, 0.10f, 1f, true, "center"),
        "notif_list"    to AODPosition(0.5f, 0.48f, 1f, true, "center"),
        // Incoming-notification takeover.
        "alert_heading" to AODPosition(0.5f, 0.18f, 1f, true, "center"),
        "alert_art"     to AODPosition(0.5f, 0.36f, 1f, true, "center"),
        "alert_card"    to AODPosition(0.5f, 0.60f, 1f, true, "center"),
        "alert_actions" to AODPosition(0.5f, 0.82f, 1f, true, "center"),
        // Incoming-call takeover.
        "call_heading"  to AODPosition(0.5f, 0.18f, 1f, true, "center"),
        "call_art"      to AODPosition(0.5f, 0.38f, 1f, true, "center"),
        "call_controls" to AODPosition(0.5f, 0.68f, 1f, true, "center"),
        // Charging page.
        "charge_heading" to AODPosition(0.5f, 0.20f, 1f, true, "center"),
        "charge_art"     to AODPosition(0.5f, 0.40f, 1f, true, "center"),
        "charge_intel"   to AODPosition(0.5f, 0.66f, 1f, true, "center"),
    )

    /** Clamps a position to the bounds the editor/live AOD both rely on. */
    fun normalized(pos: AODPosition): AODPosition = pos.copy(
        x = pos.x.coerceIn(0f, 1f),
        y = pos.y.coerceIn(0f, 1f),
        scale = pos.scale.coerceIn(0.4f, 2.5f),
        align = if (pos.align in Alignments) pos.align else "center"
    )

    private val legacyKeys = mapOf(
        "clock"         to "pos_clock",
        "date"          to "pos_date",
        "charging"      to "pos_charging",
    )

    fun read(prefs: SharedPreferences, element: String): AODPosition {
        if (prefs.contains("${element}_pos_x")) {
            return normalized(
                AODPosition(
                    x       = prefs.getFloat("${element}_pos_x", 0.5f),
                    y       = prefs.getFloat("${element}_pos_y", 0.5f),
                    scale   = prefs.getFloat("${element}_scale", 1f),
                    visible = prefs.getBoolean("${element}_visible", true),
                    align   = prefs.getString("${element}_align", "center") ?: "center"
                )
            )
        }
        val legacy = prefs.getString(legacyKeys[element], null)
        val fallback = Defaults[element] ?: AODPosition(0.5f, 0.5f, 1f, true)
        val migrated = preset(legacy) ?: fallback
        return if (legacy == "hidden") migrated.copy(visible = false) else migrated
    }

    fun save(prefs: SharedPreferences, element: String, pos: AODPosition) {
        val pos = normalized(pos)
        prefs.edit()
            .putFloat("${element}_pos_x", pos.x)
            .putFloat("${element}_pos_y", pos.y)
            .putFloat("${element}_scale", pos.scale)
            .putBoolean("${element}_visible", pos.visible)
            .putString("${element}_align", pos.align)
            .apply()
    }

    private fun preset(name: String?): AODPosition? = when (name) {
        "top_left"      -> AODPosition(0f, 0f, 1f, true)
        "top_center"    -> AODPosition(0.5f, 0f, 1f, true)
        "top_right"     -> AODPosition(1f, 0f, 1f, true)
        "center_left"   -> AODPosition(0f, 0.5f, 1f, true)
        "center"        -> AODPosition(0.5f, 0.5f, 1f, true)
        "center_right"  -> AODPosition(1f, 0.5f, 1f, true)
        "bottom_left"   -> AODPosition(0f, 1f, 1f, true)
        "bottom_center" -> AODPosition(0.5f, 1f, 1f, true)
        "bottom_right"  -> AODPosition(1f, 1f, 1f, true)
        else            -> null
    }
}
