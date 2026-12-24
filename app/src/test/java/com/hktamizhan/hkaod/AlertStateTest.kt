package com.hktamizhan.hkaod

import org.junit.Assert.*
import org.junit.Test

class AlertStateTest {
    private fun item(id: String, time: Long = 99L) = AodNotice(id, "Example", "Subject", "Text", time)

    @Test fun stackKeepsAllActiveNoticesNewestFirst() {
        var feed = AlertState()
        repeat(32) { feed = feed.post(item("pkg|id|tag$it", it.toLong()), false, 0) }
        assertEquals(32, feed.stack.size)
        assertEquals("pkg|id|tag31", feed.stack.first().key)
        assertNull(feed.arrival)
        assertEquals(31, feed.remove("pkg|id|tag2").stack.size)
    }

    @Test fun replacingOrRemovingOneNoticeDoesNotDropAnother() {
        val first = AlertState().post(item("a"), true, 100)
        val second = first.post(item("b"), true, 200)
        assertEquals("b", second.arrival?.key)
        assertEquals(6200L, second.arrival?.expiresAt)
        assertEquals(second, second.expire(first.arrival))
        assertEquals(second.arrival, second.remove("a").arrival)
        assertNull(second.remove("b").arrival)
        assertEquals(2, second.expire(second.arrival).stack.size)
    }

    @Test fun alertLifetimeUsesConfiguredTimeout() {
        val feed = AlertState().post(item("a"), true, 1_000, alertTimeoutMs = 15_000)
        assertEquals(16_000L, feed.arrival?.expiresAt)
        // Default stays at the original 6 seconds.
        assertEquals(6_000L, AlertState().post(item("a"), true, 0).arrival?.expiresAt)
    }

    @Test fun ordinaryUpdatesDoNotRetriggerAlerts() {
        val existing = AlertState(listOf(item("a")))
        val updated = existing.post(item("a", 101), true, 10)
        assertNull(updated.arrival)
        assertEquals(101L, updated.stack.single().time)
        val message = updated.post(item("a", 102).copy(messageTime = 102), true, 20)
        assertEquals("a", message.arrival?.key)
        assertEquals(1, message.stack.size)
    }

    @Test fun silentPostDoesNotInterruptVisibleArrival() {
        val feed = AlertState().post(item("a"), true, 0)
        val silent = feed.post(item("b"), false, 2000)
        assertEquals(feed.arrival, silent.arrival)
        assertNull(silent.expire(feed.arrival).arrival)
    }
}
