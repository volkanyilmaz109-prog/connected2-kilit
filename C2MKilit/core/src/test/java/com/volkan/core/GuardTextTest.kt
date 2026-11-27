package com.volkan.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardTextTest {
    @Test
    fun buttonTextsMatch() {
        assertTrue(GuardEngine.startsWithWord("Kaldır", "Kaldır"))
        assertTrue(GuardEngine.startsWithWord("KALDIR", "Kaldır"))
        assertTrue(GuardEngine.startsWithWord("Kaldır (12 MB)", "Kaldır"))
        assertTrue(GuardEngine.startsWithWord("  Durmaya zorla ", "Durmaya zorla"))
        assertTrue(GuardEngine.startsWithWord("Force stop", "Force stop"))
    }

    @Test
    fun otherTextsDoNotMatch() {
        assertFalse(GuardEngine.startsWithWord("Kapalı", "Kapat"))
        assertFalse(GuardEngine.startsWithWord("Pil kullanımı", "Kullan"))
        assertFalse(GuardEngine.startsWithWord("Stopwatch", "Stop"))
        assertFalse(GuardEngine.startsWithWord("Kaldırıldı", "Kaldır"))
        assertFalse(GuardEngine.startsWithWord(null, "Kaldır"))
    }
}
