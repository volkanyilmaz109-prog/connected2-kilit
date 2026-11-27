package com.volkan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealerTest {
    private val vocd = "com.volkan.c2mblocker/com.volkan.c2mblocker.BlockerService"
    private val voc2 = "com.volkan.voc2/com.volkan.voc2.C2LockService"
    private val talkback = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"

    @Test
    fun appendsWithoutRemovingOtherServices() {
        assertEquals("$talkback:$vocd", Healer.addService(talkback, vocd))
        assertEquals(vocd, Healer.addService(null, vocd))
        assertEquals(vocd, Healer.addService("", vocd))
        assertEquals("$talkback:$voc2:$vocd", Healer.addService("$talkback:$voc2", vocd))
    }

    @Test
    fun doesNotWriteWhenAlreadyPresent() {
        assertNull(Healer.addService("$talkback:$vocd", vocd))
        // Kısa ad ve büyük / küçük harf farkı da aynı bileşen.
        assertNull(Healer.addService("com.volkan.c2mblocker/.BlockerService", vocd))
        assertNull(Healer.addService(vocd.uppercase(), vocd))
    }

    @Test
    fun shortFormOfComponent() {
        assertEquals("com.volkan.voc2/.C2LockService", Healer.shortForm(voc2))
        assertEquals("a/b.C", Healer.shortForm("a/b.C"))
    }
}
