package com.volkan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {

    @Test
    fun versionParts_readsTags() {
        assertEquals(listOf(3, 2), Updater.versionParts("v3.2"))
        assertEquals(listOf(3, 2, 1), Updater.versionParts("3.2.1"))
        assertEquals(listOf(4, 0), Updater.versionParts("v4.0-beta"))
        assertEquals(emptyList<Int>(), Updater.versionParts("latest"))
    }

    @Test
    fun isNewer_comparesNumerically() {
        assertTrue(Updater.isNewer("v3.10", "3.9"))
        assertTrue(Updater.isNewer("v3.2.1", "3.2"))
        assertTrue(Updater.isNewer("v4.0", "3.2"))
        assertFalse(Updater.isNewer("v3.2", "3.2"))
        assertFalse(Updater.isNewer("v3.2.0", "3.2"))
        assertFalse(Updater.isNewer("v3.1", "3.2"))
        assertFalse(Updater.isNewer("nightly", "3.2"))
    }

    @Test
    fun isNewer_preReleaseIsOlderThanRelease() {
        assertTrue(Updater.isNewer("v5.0", "5.0-faz0"))
        assertTrue(Updater.isNewer("v5.0-faz1", "5.0-faz0"))
        assertFalse(Updater.isNewer("v5.0-faz0", "5.0"))
        assertFalse(Updater.isNewer("v5.0", "5.0"))
        assertFalse(Updater.isNewer("v5.0-faz0", "5.0-faz0"))
        assertTrue(Updater.isNewer("v5.0-faz10", "5.0-faz9"))
        assertTrue(Updater.isNewer("v5.1-faz0", "5.0"))
        assertFalse(Updater.isNewer("v4.9", "5.0-faz0"))
    }

    @Test
    fun tagPrefixSeparatesTheTwoApps() {
        assertEquals("5.0", Updater.versionOfTag("v5.0", "v"))
        assertEquals(null, Updater.versionOfTag("voc2-v1.0", "v"))
        assertEquals("1.0", Updater.versionOfTag("voc2-v1.0", "voc2-v"))
        assertEquals(null, Updater.versionOfTag("v5.0", "voc2-v"))
        assertEquals(null, Updater.versionOfTag("vnext", "v"))
    }

    private fun rel(tag: String, apk: String?, draft: Boolean = false, pre: Boolean = false) = Updater.Listed(
        tag, draft, pre, "notlar",
        listOfNotNull(apk?.let { Updater.Asset(it, "https://x/$it", 10) }, Updater.Asset("checksums.txt", "https://x/c", 1)),
    )

    @Test
    fun pickTakesNewestOwnReleaseWithExactApkName() {
        val list = listOf(
            rel("voc2-v1.1", "VOC2-v1.1.apk"),
            rel("v5.1", "VOCD-v5.1.apk", draft = true),
            rel("v5.0-faz2", "VOCD-v5.0-faz2.apk", pre = true),
            rel("v5.0", "VOCD-v5.0.apk"),
            rel("v4.9", "VOCD-v4.9.apk"),
            rel("v4.10", "baska.apk"),
        )
        val vocd = Updater.pick(list, "v", "VOCD-")!!
        assertEquals("v5.0", vocd.tag)
        assertEquals("https://x/VOCD-v5.0.apk", vocd.apkUrl)
        val voc2 = Updater.pick(list, "voc2-v", "VOC2-")!!
        assertEquals("voc2-v1.1", voc2.tag)
        assertEquals(null, Updater.pick(listOf(rel("v5.0", null)), "v", "VOCD-"))
        assertEquals("VOC2-v1.0.apk", Updater.apkName("VOC2-", "1.0"))
    }

    @Test
    fun preRelease_readsSuffix() {
        assertEquals("faz0", Updater.preRelease("5.0-faz0"))
        assertEquals("", Updater.preRelease("v3.2.1"))
        assertEquals("beta", Updater.preRelease("v4.0-BETA"))
        assertEquals("", Updater.preRelease("5.0+build7"))
    }
}
