package com.hktamizhan.hkaod

internal data class AodNotice(
    val key: String,
    val app: String,
    val title: String,
    val body: String,
    val time: Long,
    val messageTime: Long = 0L
)

internal data class Arrival(val key: String, val expiresAt: Long)

internal data class AlertState(
    val stack: List<AodNotice> = emptyList(),
    val arrival: Arrival? = null
) {
    fun post(notice: AodNotice, allowAlert: Boolean, now: Long, alertTimeoutMs: Long = 6000L): AlertState {
        val old = stack.firstOrNull { it.key == notice.key }
        // A conversation can reuse a notification ID for each new message.
        val fresh = old == null || notice.messageTime > old.messageTime
        val next = if (fresh && allowAlert) Arrival(notice.key, now + alertTimeoutMs) else arrival
        val updated = (stack.filterNot { it.key == notice.key } + notice).sortedByDescending { it.time }
        return AlertState(updated, next)
    }

    fun remove(key: String) = AlertState(
        stack.filterNot { it.key == key }, arrival?.takeUnless { it.key == key }
    )

    fun expire(expected: Arrival?) = if (arrival == expected) copy(arrival = null) else this
}
