package com.volkan.core

import com.volkan.core.LockPolicy.Leave
import com.volkan.core.LockPolicy.Reason
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockPolicyTest {

    @Test
    fun configurationChangeDoesNotLock() {
        assertFalse(LockPolicy.lockOnStop(changingConfigurations = true, leave = null))
        // Yeniden yaratılan etkinlikte geçici çıkış yok: ON_START kilitlemez.
        assertFalse(LockPolicy.lockOnStart(leave = null, nowMs = 1_000))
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
            assertFalse(LockPolicy.lockOnStart(leave, 10_000 + 30_000))
            assertFalse(LockPolicy.lockOnStart(leave, 10_000 + LockPolicy.SHORT_LEAVE_MS))
            assertTrue(LockPolicy.lockOnStart(leave, 10_000 + LockPolicy.SHORT_LEAVE_MS + 1))
            // Saat geri gitmiş görünüyorsa (yeniden başlatma) kilitle.
            assertTrue(LockPolicy.lockOnStart(leave, 5_000))
        }
    }

    @Test
    fun settingsAndInstallHaveLongerLimit() {
        for (r in listOf(Reason.Settings, Reason.Install)) {
            val leave = Leave(r, 0)
            assertFalse(LockPolicy.lockOnStart(leave, LockPolicy.SETTINGS_LEAVE_MS))
            assertTrue(LockPolicy.lockOnStart(leave, LockPolicy.SETTINGS_LEAVE_MS + 1))
        }
    }
}
