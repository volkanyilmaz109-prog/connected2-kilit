package com.volkan.c2mblocker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class C2RecorderTest {
    @Test
    fun maskedModeNeverShowsText() {
        assertFalse(C2Recorder.showPlain("Sohbet", plain = false, private = false, clickable = true, selected = true, yRel = 0.95f))
    }

    @Test
    fun plainModeShowsShortInterfaceTexts() {
        // Alt menüdeki sekme adı ve üst çubuktaki başlık
        assertTrue(C2Recorder.showPlain("Sohbet", plain = true, private = false, clickable = false, selected = false, yRel = 0.95f))
        assertTrue(C2Recorder.showPlain("Profil", plain = true, private = false, clickable = false, selected = false, yRel = 0.05f))
        // Ekranın ortasında ama tıklanabilir bir düğme
        assertTrue(C2Recorder.showPlain("Takip et", plain = true, private = false, clickable = true, selected = false, yRel = 0.5f))
    }

    @Test
    fun chatContentStaysMasked() {
        // Sohbet balonu / yazma alanı altındaki metin
        assertFalse(C2Recorder.showPlain("naber", plain = true, private = true, clickable = true, selected = false, yRel = 0.9f))
        // Ekranın ortasındaki tıklanamaz metin
        assertFalse(C2Recorder.showPlain("naber", plain = true, private = false, clickable = false, selected = false, yRel = 0.5f))
        // Uzun ya da çok satırlı metin
        assertFalse(C2Recorder.showPlain("a".repeat(31), plain = true, private = false, clickable = true, selected = false, yRel = 0.05f))
        assertFalse(C2Recorder.showPlain("bir\niki", plain = true, private = false, clickable = true, selected = false, yRel = 0.05f))
    }
}
