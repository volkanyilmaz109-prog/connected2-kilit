package com.volkan.core

/**
 * Sıkı modun korduğu dört ekranın saf (test edilebilir) tanıma kuralları. Ekran ağacına bakan
 * kısım GuardEngine'de; burada paket, sınıf adı ve konum kararları var.
 *
 * Tanıma sırası dilden bağımsızdır: önce pencere sınıf adı, sonra düğme kimlikleri
 * (viewIdResourceName), sonra uygulamanın kendi metinleri (adı, açıklamasından işaret metni;
 * bunlar telefonun diline göre değişmez). Telefon diline bağlı düğme metinleri yalnızca son çare.
 */
object GuardRules {
    /** Korunan ekranların sahibi olabilecek paketler (ayarlar, güvenlik merkezi, izinler, kurulum). */
    @JvmField
    val GUARDED_PKGS = setOf(
        "com.android.settings", "com.miui.securitycenter", "com.xiaomi.misettings",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.samsung.android.lool",
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.miui.packageinstaller",
        // Xiaomi temizleyici: toplu "uygulamaları kaldır" ekranı (B7). Cihaz yöneticisi etkinken
        // kaldırma sistemde reddedilir; burada yalnızca başlık kuralıyla bakılır ve günlüğe yazılır.
        "com.miui.cleanmaster",
    )

    @JvmField
    val INSTALLER_PKGS = setOf(
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.miui.packageinstaller",
    )

    /**
     * Uygulama bilgisi sayfasının bilinen sınıf adları (AOSP, MIUI / HyperOS). Telefondan olay
     * günlüğüyle (WINDOW kayıtları) doğrulanmalı; bilinmeyenler için başlık + düğme kuralı var.
     */
    private val APP_INFO_CLASSES = listOf(
        "InstalledAppDetails", "InstalledAppDetailsTop", "AppInfoDashboardFragment",
        "ApplicationsDetailsActivity", "AppDetailsActivity", "AMAppInfomationActivity",
    )

    /** Uygulama bilgisi sayfasındaki kaldır / durdur düğmelerinin kimlikleri (paket önekisiz). */
    @JvmField
    val APP_INFO_BUTTON_IDS = listOf("uninstall_button", "force_stop_button", "button2")

    /** Başlık sayfanın üst bölümünde olmalı: pencere yüksekliğinin bu oranının üstünde. */
    const val TITLE_REGION = 0.4f

    @JvmStatic
    fun isGuardedPkg(pkg: String?): Boolean = pkg != null && pkg in GUARDED_PKGS

    @JvmStatic
    fun isInstaller(pkg: String?): Boolean = pkg != null && pkg in INSTALLER_PKGS

    @JvmStatic
    fun isLauncher(pkg: String): Boolean = pkg.contains("launcher") || pkg == "com.miui.home"

    /** "com.android.settings.applications.InstalledAppDetailsTop" → "InstalledAppDetailsTop". */
    @JvmStatic
    fun simpleName(cls: String?): String = cls.orEmpty().substringAfterLast('.').substringAfterLast('$')

    @JvmStatic
    fun isAppInfoClass(cls: String?): Boolean {
        val s = simpleName(cls)
        return APP_INFO_CLASSES.any { s.equals(it, ignoreCase = true) }
    }

    /** Kurulum aracının kaldırma ekranı / iletişim kutusu (UninstallerActivity, UninstallAlertDialog...). */
    @JvmStatic
    fun isUninstallClass(cls: String?): Boolean = simpleName(cls).contains("Uninstall", ignoreCase = true)

    /** Cihaz yöneticisini etkinleştirme / kaldırma ekranı (DeviceAdminAdd). */
    @JvmStatic
    fun isDeviceAdminClass(cls: String?): Boolean = simpleName(cls).contains("DeviceAdminAdd", ignoreCase = true)

    /** Metin tam olarak uygulamanın adı mı (büyük / küçük harf ve boşluk önemsiz). */
    @JvmStatic
    fun isExactName(text: CharSequence?, appName: String): Boolean =
        text != null && text.toString().trim().equals(appName, ignoreCase = true)

    /** Düğümün üst kenarı pencerenin üst bölümünde mi (başlık bölgesi). */
    @JvmStatic
    fun inTitleRegion(nodeTop: Int, winTop: Int, winHeight: Int): Boolean =
        winHeight > 0 && nodeTop < winTop + winHeight * TITLE_REGION

    /**
     * Güncelleme kurulurken kurulum aracı kuralı kısa süre beklemede: yalnızca uygulamanın kendi
     * güncelleme iletişim kutusu için. Kurulum aracından başka bir uygulamaya geçilince ya da
     * süre dolunca biter (B2).
     */
    class InstallerPause(private val maxMs: Long = 3 * 60_000L) {
        private var until = 0L
        private var installerSeen = false

        fun start(now: Long) {
            until = now + maxMs
            installerSeen = false
        }

        fun stop() {
            until = 0L
            installerSeen = false
        }

        fun active(now: Long): Boolean = now < until

        /** Pencere değişimi: kurulum aracı görüldükten sonra başka bir paket öne gelince biter. */
        fun onWindow(pkg: String, ownPkg: String, now: Long) {
            if (!active(now)) return
            when {
                isInstaller(pkg) -> installerSeen = true
                pkg == ownPkg || pkg == "com.android.systemui" -> Unit
                installerSeen -> stop()
            }
        }
    }
}
