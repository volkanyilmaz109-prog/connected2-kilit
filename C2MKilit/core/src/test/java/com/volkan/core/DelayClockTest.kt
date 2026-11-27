package com.volkan.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DelayClockTest {
    private val h = 3_600_000L

    @Test
    fun sameBootCountsElapsedTimeOnly() {
        val p = Progress.start(ClockNow(wall = 1_000_000, elapsed = 10_000, boot = 5))
        assertEquals(2 * h, p.observe(ClockNow(wall = 1_000_000 + 2 * h, elapsed = 10_000 + 2 * h, boot = 5)).accumulated)
    }

    @Test
    fun movingTheClockDoesNotChangeTheCount() {
        val p = Progress.start(ClockNow(wall = 100 * h, elapsed = 0, boot = 1))
        // Saat 30 saat ileri alındı ama yalnızca 1 saat geçti.
        assertEquals(h, p.observe(ClockNow(wall = 131 * h, elapsed = h, boot = 1)).accumulated)
        // Saat geri alındı: aynı açılışta sayaç yine ilerler.
        assertEquals(h, p.observe(ClockNow(wall = 50 * h, elapsed = h, boot = 1)).accumulated)
    }

    @Test
    fun rebootKeepsTimeSeenBefore() {
        var p = Progress.start(ClockNow(wall = 100 * h, elapsed = 5 * h, boot = 1))
        p = p.observe(ClockNow(wall = 103 * h, elapsed = 8 * h, boot = 1)) // 3 saat
        // Yeniden başlatma; yeni açılıştan beri 2 saat (kapalı kalınan süre sayılmaz).
        p = p.observe(ClockNow(wall = 110 * h, elapsed = 2 * h, boot = 2))
        assertEquals(5 * h, p.accumulated)
        p = p.observe(ClockNow(wall = 111 * h, elapsed = 3 * h, boot = 2))
        assertEquals(6 * h, p.accumulated)
    }

    @Test
    fun rebootWithClockSetBackRestarts() {
        var p = Progress.start(ClockNow(wall = 100 * h, elapsed = 0, boot = 1))
        p = p.observe(ClockNow(wall = 120 * h, elapsed = 20 * h, boot = 1))
        p = p.observe(ClockNow(wall = 90 * h, elapsed = h, boot = 2))
        assertEquals(0, p.accumulated)
    }

    @Test
    fun rebootIsDetectedWithoutBootCount() {
        var p = Progress.start(ClockNow(wall = 100 * h, elapsed = 10 * h, boot = -1))
        p = p.observe(ClockNow(wall = 101 * h, elapsed = 11 * h, boot = -1))
        p = p.observe(ClockNow(wall = 102 * h, elapsed = h / 2, boot = -1)) // elapsed geriledi
        assertEquals(h + h / 2, p.accumulated)
    }

    @Test
    fun encodeRoundTrip() {
        val p = Progress(3, 123, 456, 789)
        assertEquals(p, Progress.decode(p.encode()))
        assertEquals(null, Progress.decode("bozuk"))
        assertEquals(null, Progress.decode(null))
    }
}
