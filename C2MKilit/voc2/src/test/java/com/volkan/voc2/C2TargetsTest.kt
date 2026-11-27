package com.volkan.voc2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class C2TargetsTest {
    private val own = "com.volkan.voc2"

    @Test
    fun launcherKeyboardAndSettingsAreNotSuggested() {
        assertFalse(C2Targets.isCandidate("com.miui.home", own, null))
        assertFalse(C2Targets.isCandidate("com.google.android.apps.nexuslauncher", own, null))
        assertFalse(C2Targets.isCandidate("com.android.settings", own, null))
        assertFalse(C2Targets.isCandidate("com.miui.securitycenter", own, null))
        assertFalse(C2Targets.isCandidate("com.miui.packageinstaller", own, null))
        assertFalse(C2Targets.isCandidate("com.android.systemui", own, null))
        assertFalse(C2Targets.isCandidate("com.google.android.inputmethod.latin", own, null))
        assertFalse(C2Targets.isCandidate("com.touchtype.swiftkey", own, "com.touchtype.swiftkey"))
        assertFalse(C2Targets.isCandidate(own, own, null))
        assertFalse(C2Targets.isCandidate("com.volkan.c2mblocker", own, null))
    }

    @Test
    fun ordinaryAppsAreSuggested() {
        assertTrue(C2Targets.isCandidate("com.connected2.ozzy.c2m", own, "com.touchtype.swiftkey"))
        assertTrue(C2Targets.isCandidate("org.telegram.messenger", own, null))
    }

    @Test
    fun removingAPackageIsARelaxation() {
        assertFalse(C2Targets.removesAny("a.b", "a.b, c.d"))
        assertFalse(C2Targets.removesAny("a.b,c.d", " c.d , a.b "))
        assertTrue(C2Targets.removesAny("a.b,c.d", "a.b"))
        assertTrue(C2Targets.removesAny("a.b", ""))
    }

    @Test
    fun recentListKeepsNewestFirstWithoutDuplicates() {
        assertEquals(listOf("a"), C2Targets.pushRecent(emptyList(), "a", 3))
        assertEquals(listOf("b", "a"), C2Targets.pushRecent(listOf("a"), "b", 3))
        assertEquals(listOf("a", "b"), C2Targets.pushRecent(listOf("b", "a"), "a", 3))
        assertEquals(listOf("d", "c", "b"), C2Targets.pushRecent(listOf("c", "b", "a"), "d", 3))
    }
}
