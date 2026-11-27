package com.volkan.c2mblocker

import com.volkan.c2mblocker.LockPolicy.Leave
import com.volkan.c2mblocker.LockPolicy.Reason
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockPolicyTest {

    @Test
    fun configurationChangeDoesNotLock() {
        assertFalse(LockPolicy.lockOnStop(changingConfigurations = true, leave = null))
        // Yeniden yaratılan etkinlikte geçici çıkış yok: ON_START kilitlemez.
        assertFalse(LockPolicy.lockOnStart(leave = null, nowMs = 1_000, graceRemainingMs = 0))
    }

    @Test
    fun leavingTheAppLocks() {
        assertTrue(LockPolicy.lockOnStop(changingConfigurations = false, leave = null))
    }

    @Test
    fun temporaryLeaveDoesNotLockOnStop() {
        for (r in Reason.entries) {
            assertFalse(LockPolicy.lockOnStop(changingConfigurations = false, leave = Leave(r, 0)))
        }
    }

    @Test
    fun pickerAndShareHaveShortLimit() {
        for (r in listOf(Reason.Picker, Reason.Share)) {
            val leave = Leave(r, 10_000)
            assertFalse(LockPolicy.lockOnStart(leave, 10_000 + 30_000, graceRemainingMs = 0))
            assertFalse(LockPolicy.lockOnStart(leave, 10_000 + LockPolicy.SHORT_LEAVE_MS, graceRemainingMs = 0))
            assertTrue(LockPolicy.lockOnStart(leave, 10_000 + LockPolicy.SHORT_LEAVE_MS + 1, graceRemainingMs = 0))
            // Saat geri gitmiş görünüyorsa (yeniden başlatma) kilitle.
            assertTrue(LockPolicy.lockOnStart(leave, 5_000, graceRemainingMs = 0))
        }
    }

    @Test
    fun settingsLeaveFollowsGrace() {
        val leave = Leave(Reason.Settings, 0)
        assertFalse(LockPolicy.lockOnStart(leave, 60_000, graceRemainingMs = 1))
        assertTrue(LockPolicy.lockOnStart(leave, 60_000, graceRemainingMs = 0))
        val install = Leave(Reason.Install, 0)
        assertFalse(LockPolicy.lockOnStart(install, 60_000, graceRemainingMs = 5_000))
        assertTrue(LockPolicy.lockOnStart(install, 60_000, graceRemainingMs = 0))
    }
}
