package com.volkan.c2mblocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EventLogTest {
    @Test
    fun formatAndParseRoundTrip() {
        val e = EventLog.Entry(1_700_000_000_000, EventLog.GUARD, "com.android.settings",
            "com.android.settings.SubSettings", "düğme: Kaldır", "Kaldır", "geri + ana ekran")
        assertEquals(e, EventLog.parse(EventLog.format(e)))
    }

    @Test
    fun tabsAndNewlinesDoNotBreakTheLine() {
        val e = EventLog.Entry(1, "SITE", "a\tb", "c\nd", "r", "x\ty", "z")
        val line = EventLog.format(e)
        assertFalse(line.contains('\n'))
        assertEquals(7, line.split('\t').size)
        assertEquals("a b", EventLog.parse(line)!!.pkg)
    }

    @Test
    fun snippetIsCutTo40() {
        val long = "a".repeat(100)
        val parsed = EventLog.parse(EventLog.format(EventLog.Entry(1, "T", "", "", "", long, "")))!!
        assertEquals(EventLog.SNIPPET + 1, parsed.snippet.length) // 40 harf + "…"
    }

    @Test
    fun badLinesAreSkipped() {
        assertNull(EventLog.parse("bozuk"))
        assertNull(EventLog.parse("x\ta\tb\tc\td\te\tf"))
    }

    @Test
    fun maskKeepsOnlyFirstLetterAndLength() {
        assertEquals("M…(7)", EventLog.mask("Merhaba"))
        assertEquals("", EventLog.mask("   "))
        assertEquals("o…(5).com", EventLog.maskHost("ornek.com"))
        assertEquals("a…(5).org", EventLog.maskHost("a.b.c.org"))
    }

    @Test
    fun ringFileKeepsLastMaxLines() {
        val dir = Files.createTempDirectory("ring").toFile()
        val f = File(dir, "r.txt")
        val ring = RingFile(f, 5)
        for (i in 1..23) ring.append("satır $i")
        assertEquals((19..23).map { "satır $it" }, ring.lines())
        // Dosya sınırsız büyümez: en fazla 2×max satır.
        assertTrue(f.readLines().size < 10)
        // Yeniden açılınca da son satırlar okunur.
        assertEquals((19..23).map { "satır $it" }, RingFile(f, 5).lines())
        ring.clear()
        assertTrue(ring.lines().isEmpty())
        dir.deleteRecursively()
    }

    @Test
    fun ringFileSizeComesFromCounter() {
        val dir = Files.createTempDirectory("ring").toFile()
        val f = File(dir, "r.txt")
        val ring = RingFile(f, 5)
        assertEquals(0, ring.size())
        for (i in 1..3) ring.append("satır $i")
        assertEquals(3, ring.size())
        for (i in 4..12) ring.append("satır $i")
        assertEquals(5, ring.size())
        // Yeniden açılınca dosyadan bir kez sayılır.
        assertEquals(5, RingFile(f, 5).size())
        ring.clear()
        assertEquals(0, ring.size())
        dir.deleteRecursively()
    }
}
