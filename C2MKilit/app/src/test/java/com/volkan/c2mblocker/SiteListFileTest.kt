package com.volkan.c2mblocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Site listesinin atomik kaydı (AtomicFile). */
class SiteListFileTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun writtenListReadsBack() {
        val f = File(tmp.root, "blocked_sites.txt")
        assertEquals(emptySet<String>(), SiteBlocklist.readList(f))
        SiteBlocklist.writeList(f, sequenceOf("a.com", "b.net", "kelime"))
        assertEquals(setOf("a.com", "b.net", "kelime"), SiteBlocklist.readList(f))
    }

    @Test
    fun failedWriteKeepsOldList() {
        val f = File(tmp.root, "blocked_sites.txt")
        SiteBlocklist.writeList(f, sequenceOf("a.com", "b.net"))
        val broken = sequence {
            yield("c.org")
            throw IOException("disk dolu")
        }
        try {
            SiteBlocklist.writeList(f, broken)
            fail("hata yukarı iletilmeli")
        } catch (e: IOException) {
            assertEquals("disk dolu", e.message)
        }
        assertEquals(setOf("a.com", "b.net"), SiteBlocklist.readList(f))
        // Yarım kalan geçici dosya silinmiş olmalı.
        assertFalse(File(tmp.root, "blocked_sites.txt.new").exists())
        assertTrue(f.exists())
    }
}
