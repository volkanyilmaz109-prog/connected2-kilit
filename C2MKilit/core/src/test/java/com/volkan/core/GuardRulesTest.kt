package com.volkan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardRulesTest {

    @Test
    fun onlySettingsInstallerAndPermissionPackagesAreGuarded() {
        assertTrue(GuardRules.isGuardedPkg("com.android.settings"))
        assertTrue(GuardRules.isGuardedPkg("com.miui.securitycenter"))
        assertTrue(GuardRules.isGuardedPkg("com.miui.packageinstaller"))
        // Ana ekran artık korunan paket değil: kaldırmayı cihaz yöneticisi sistemde engeller.
        assertFalse(GuardRules.isGuardedPkg("com.miui.home"))
        assertFalse(GuardRules.isGuardedPkg("com.android.launcher3"))
        assertFalse(GuardRules.isGuardedPkg(null))
    }

    @Test
    fun classNamesAreRecognisedRegardlessOfPackagePath() {
        assertEquals("InstalledAppDetailsTop", GuardRules.simpleName("com.android.settings.applications.InstalledAppDetailsTop"))
        assertEquals("DeviceAdminAdd", GuardRules.simpleName("com.android.settings.Settings\$DeviceAdminAdd"))
        assertTrue(GuardRules.isAppInfoClass("com.android.settings.applications.InstalledAppDetailsTop"))
        assertTrue(GuardRules.isAppInfoClass("com.miui.appmanager.ApplicationsDetailsActivity"))
        assertFalse(GuardRules.isAppInfoClass("com.android.settings.SubSettings"))
        assertFalse(GuardRules.isAppInfoClass("com.android.settings.Settings\$ManageApplicationsActivity"))
        assertTrue(GuardRules.isUninstallClass("com.android.packageinstaller.UninstallerActivity"))
        assertTrue(GuardRules.isUninstallClass("com.miui.packageInstaller.UninstallAlertDialogActivity"))
        assertFalse(GuardRules.isUninstallClass("com.android.packageinstaller.PackageInstallerActivity"))
        assertTrue(GuardRules.isDeviceAdminClass("com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd"))
        assertFalse(GuardRules.isDeviceAdminClass("com.android.settings.DeviceAdminSettings"))
    }

    @Test
    fun titleMustBeTheExactNameInTheUpperRegion() {
        assertTrue(GuardRules.isExactName(" VOCD ", "VOCD"))
        assertTrue(GuardRules.isExactName("vocd", "VOCD"))
        assertFalse(GuardRules.isExactName("VOCD'nin arka planda çalışmasına izin verilsin mi?", "VOCD"))
        assertFalse(GuardRules.isExactName("VOC2", "VOCD"))
        assertTrue(GuardRules.inTitleRegion(nodeTop = 200, winTop = 0, winHeight = 2400))
        assertFalse(GuardRules.inTitleRegion(nodeTop = 1500, winTop = 0, winHeight = 2400))
        assertTrue(GuardRules.inTitleRegion(nodeTop = 820, winTop = 800, winHeight = 600)) // iletişim kutusu
        assertFalse(GuardRules.inTitleRegion(nodeTop = 0, winTop = 0, winHeight = 0))
    }

    @Test
    fun installerPauseEndsWhenLeavingTheInstaller() {
        val p = GuardRules.InstallerPause(maxMs = 1000)
        assertFalse(p.active(0))
        p.start(now = 100)
        assertTrue(p.active(200))
        p.onWindow("com.volkan.c2mblocker", "com.volkan.c2mblocker", 210) // kendi ekranı: sürer
        p.onWindow("com.miui.home", "com.volkan.c2mblocker", 220) // kurulum aracı henüz görülmedi
        assertTrue(p.active(230))
        p.onWindow("com.miui.packageinstaller", "com.volkan.c2mblocker", 300)
        p.onWindow("com.android.systemui", "com.volkan.c2mblocker", 310)
        assertTrue(p.active(320))
        p.onWindow("com.miui.home", "com.volkan.c2mblocker", 400) // kurulum iptal, ana ekrana dönüldü
        assertFalse(p.active(410))
    }

    @Test
    fun installerPauseExpires() {
        val p = GuardRules.InstallerPause(maxMs = 1000)
        p.start(now = 0)
        assertTrue(p.active(999))
        assertFalse(p.active(1000))
    }
}
