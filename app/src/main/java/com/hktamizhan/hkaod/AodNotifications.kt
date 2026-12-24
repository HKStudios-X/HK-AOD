package com.hktamizhan.hkaod

import android.app.Notification
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** In-memory only. Android's full key distinguishes tags, users and repeated integer IDs. */
internal object AodNotifications {
    private val current = MutableStateFlow(AlertState())
    private var browsingUntil = 0L
    fun interact() { browsingUntil = SystemClock.elapsedRealtime() + 10_000L }
    fun endSession() {
        browsingUntil = 0L
        dismiss()
    }
    val state = current.asStateFlow()
    fun replace(stack: List<AodNotice>) {
        current.value = AlertState(stack.sortedByDescending { it.time })
    }
    fun post(item: AodNotice, alert: Boolean, alertTimeoutMs: Long = 6000L): Boolean {
        val previous = current.value
        val now = SystemClock.elapsedRealtime()
        val next = previous.post(item, alert && now >= browsingUntil, now, alertTimeoutMs)
        current.value = next
        return next.arrival != previous.arrival
    }
    fun remove(key: String) { current.value = current.value.remove(key) }
    fun dismiss(expected: Arrival? = current.value.arrival) { current.value = current.value.expire(expected) }
}

open class AodListener : NotificationListenerService(), SharedPreferences.OnSharedPreferenceChangeListener {
    override fun onListenerConnected() {
        super.onListenerConnected()
        settings().registerOnSharedPreferenceChangeListener(this)
        refresh()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == "show_notification_content" || key == "ambient_notifications") refresh()
    }

    private fun refresh() {
        val list = runCatching { activeNotifications }.getOrNull().orEmpty()
        AodNotifications.replace(list.mapNotNull { readNotice(it) })
    }

    override fun onListenerDisconnected() {
        clear()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        clear()
        super.onDestroy()
    }

    private fun clear() {
        settings().unregisterOnSharedPreferenceChangeListener(this)
        AodNotifications.replace(emptyList())
    }

    private fun readNotice(sbn: StatusBarNotification): AodNotice? {
        val n = sbn.notification
        if (sbn.packageName == packageName || !settings().getBoolean("ambient_notifications", true) ||
            n.visibility == Notification.VISIBILITY_SECRET ||
            n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        if (Settings.Secure.getInt(contentResolver, "lock_screen_show_notifications", 1) == 0) return null
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName.substringAfterLast('.'))
        val visible = when {
            !settings().getBoolean("show_notification_content", false) -> null
            n.visibility == Notification.VISIBILITY_PUBLIC -> n
            Settings.Secure.getInt(contentResolver, "lock_screen_allow_private_notifications", 0) == 1 -> n
            else -> n.publicVersion
        }
        val extras = visible?.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(200)
        val body = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull())
            ?.toString().orEmpty().take(600)
        @Suppress("DEPRECATION")
        val lastMessage = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? android.os.Bundle
        return AodNotice(sbn.key, app, title, body, sbn.postTime, lastMessage?.getLong("time") ?: 0L)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val item = readNotice(sbn) ?: return AodNotifications.remove(sbn.key)
        val n = sbn.notification
        val ranking = Ranking()
        val service = AODService.getService()
        val alert = service != null && !sbn.isOngoing &&
            n.flags and Notification.FLAG_FOREGROUND_SERVICE == 0 &&
            n.category != Notification.CATEGORY_CALL && n.category != Notification.CATEGORY_TRANSPORT &&
            n.category != Notification.CATEGORY_PROGRESS &&
            rankingMap.getRanking(sbn.key, ranking) && ranking.matchesInterruptionFilter() &&
            ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            ranking.suppressedVisualEffects == 0 &&
            settings().getBoolean("notification_arrivals", true) && service.canShowArrival()
        val alertTimeoutMs =
            settings().getInt("notification_alert_seconds", 6).coerceIn(2, 30) * 1000L
        if (AodNotifications.post(item, alert, alertTimeoutMs)) service?.showArrival()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        AodNotifications.remove(sbn.key)
    }
}
