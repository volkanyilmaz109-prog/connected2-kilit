package com.volkan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommitmentsTest {
    private val h = Commitments.HOUR

    private fun pending(delay: Long, start: ClockNow, confirm: Boolean = false) =
        Pending("id1", Commitments.KIND_STRICT_OFF, "", "Sıkı modu kapat", delay, Progress.start(start), confirm)

    @Test
    fun becomesDueOnlyAfterTheDelay() {
        val p = pending(24 * h, ClockNow(wall = 0, elapsed = 0, boot = 1))
        assertFalse(p.isDue(ClockNow(wall = 0, elapsed = 23 * h, boot = 1)))
        assertEquals(h, p.remainingMs(ClockNow(wall = 0, elapsed = 23 * h, boot = 1)))
        assertTrue(p.isDue(ClockNow(wall = 0, elapsed = 24 * h, boot = 1)))
    }

    @Test
    fun clockForwardDoesNotShortenTheWait() {
        val p = pending(24 * h, ClockNow(wall = 0, elapsed = 0, boot = 1))
        assertFalse(p.isDue(ClockNow(wall = 48 * h, elapsed = h, boot = 1)))
    }

    @Test
    fun encodeDecodeKeepsAllFields() {
        val a = pending(6 * h, ClockNow(1, 2, 3), confirm = true)
        val b = a.copy(id = "id2", kind = "site_remove", arg = "ornek\tcom", label = "Siteyi\nsil")
        val back = Commitments.decode(Commitments.encode(listOf(a, b)))
        assertEquals(2, back.size)
        assertEquals(a, back[0])
        assertEquals("ornek com", back[1].arg) // sekme / satır sonu temizlenir
        assertEquals("Siteyi sil", back[1].label)
        assertTrue(Commitments.decode("bozuk satır").isEmpty())
        assertTrue(Commitments.decode(null).isEmpty())
    }

    @Test
    fun hoursAreFormattedShortly() {
        assertEquals("24 saat", Commitments.formatHours(24 * h))
        assertEquals("1 sa 30 dk", Commitments.formatHours(90 * 60_000L))
        assertEquals("12 dk", Commitments.formatHours(12 * 60_000L))
        assertEquals("1 dk", Commitments.formatHours(1))
    }
}
