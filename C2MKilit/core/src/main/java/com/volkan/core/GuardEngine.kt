package com.volkan.core

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.util.Locale

/**
 * Sıkı mod koruması: uygulamanın kendi kaldırma / durdurma / erişilebilirliğini kapatma ekranı
 * önde mi? Her uygulamanın servisi (VOCD, VOC2) kendi örneğini kullanır; uygulama adı ve işaret
 * metni o uygulamanın kaynaklarından gelir (R.string.app_name, R.string.guard_marker).
 *
 * Yalnızca ekranda GÖRÜNEN metinlere bakılır. Ana ekran uygulamaları gizli bir "Kaldır"
 * bırakma alanını hep ağaçta tutuyor; görünürlüğe bakmamak ana ekranda sürekli yanlış alarm
 * verip ana ekran tuşuna basıyordu.
 *
 * Not: Faz 2'de yapısal tanımaya (pencere sınıf adı, düğme kimlikleri) geçilecek.
 */
class GuardEngine(private val service: AccessibilityService, private val handler: Handler) {
    private val appName: String = service.getString(R.string.app_name)
    private val marker: String = service.getString(R.string.guard_marker)

    private var lastGuardAt = 0L
    private var lastGuardToastAt = Long.MIN_VALUE / 2

    /** Ana ekrandayken yapılan taramalar: 5 sn'lik pencerede sayı ve toplam süre. */
    private var launcherStatSince = 0L
    private var launcherScans = 0
    private var launcherScanMs = 0L

    /** Paket → son pencere sınıf adı; koruma kaydında hangi ekran olduğunu yazmak için. */
    private val lastClassOf = HashMap<String, String>()

    fun noteClass(pkg: String, cls: CharSequence?) {
        if (lastClassOf.size > 64) lastClassOf.clear()
        lastClassOf[pkg] = cls?.toString() ?: ""
    }

    fun classOf(pkg: String?): String? = pkg?.let { lastClassOf[it] }

    /** Ana ekranda bir simgeye dokunuş: tanılama için günlüğe yaz. */
    fun onEvent(event: AccessibilityEvent) {
        val pkg = event.packageName ?: return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && isLauncher(pkg.toString())) {
            EventLog.log(service, EventLog.TAP, pkg, event.className, "ana ekran dokunuşu", eventText(event), "")
        }
    }

    /** Taramayı yapar, süresini döndürür; ana ekrandakileri ayrıca sayar. */
    fun timedGuard(root: AccessibilityNodeInfo, pkg: CharSequence?): Long {
        val t0 = SystemClock.uptimeMillis()
        guard(root, pkg)
        val took = SystemClock.uptimeMillis() - t0
        if (pkg != null && isLauncher(pkg.toString())) {
            if (launcherScans == 0) launcherStatSince = t0
            launcherScans++
            launcherScanMs += took
        }
        return took
    }

    private fun guard(root: AccessibilityNodeInfo, pkgCs: CharSequence?) {
        if (pkgCs == null) return
        val pkg = pkgCs.toString()
        val launcher = isLauncher(pkg)
        val installer = INSTALLER_PKGS.contains(pkg)
        val settings = !installer && SETTINGS_PKGS.contains(pkg)
        if (!launcher && !installer && !settings) return
        val nameHit = visibleMatch(root, appName, false) ?: return

        // Hangi kural tuttu ve hangi metin: olay günlüğü için.
        var rule: String? = null
        var hit: String? = null
        if (settings) {
            // Erişilebilirlik sayfası uygulamanın açıklamasını gösterir; uygulama bilgisi düğmeleri.
            hit = visibleMatch(root, marker, false)
            if (hit != null) rule = "işaret metni"
            for (w in SETTINGS_DANGER) {
                if (hit != null) break
                hit = visibleMatch(root, w, true)
                if (hit != null) rule = "düğme: $w"
            }
            for (w in SETTINGS_CONFIRM) {
                if (hit != null) break
                hit = visibleMatch(root, w, false)
                if (hit != null) rule = "onay: $w"
            }
        } else {
            // Kurulum aracı ya da ana ekranın kaldırma menüsü / onay kutusu.
            for (w in UNINSTALL_WORDS) {
                if (hit != null) break
                hit = visibleMatch(root, w, false)
                if (hit != null) rule = "sözcük: $w"
            }
            if (launcher && hit == null) {
                hit = visibleMatch(root, "Sil", true)
                if (hit != null) rule = "düğme: Sil"
            }
        }
        if (hit == null) return

        val now = SystemClock.uptimeMillis()
        if (now - lastGuardAt < 800) {
            EventLog.log(service, EventLog.GUARD, pkg, classOf(pkg), rule ?: "", hit, "atlandı (800 ms kısıtlaması)")
            return
        }
        lastGuardAt = now
        EventLog.log(
            service, EventLog.GUARD, pkg, classOf(pkg),
            rule + " · ad: " + EventLog.clean(nameHit, 24), hit, "geri + ana ekran",
        )
        // Önce geri: açılan menü ya da onay kutusu kapanır (ana ekrandayken ana ekran tuşu
        // ana ekranın kendi onay kutusunu kapatmıyordu). Ardından ana ekran.
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        handler.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 150)
        if (now - lastGuardToastAt > 5000) {
            lastGuardToastAt = now
            Toast.makeText(service, service.getString(R.string.guard_toast, appName), Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Ana ekran taramaları 5 sn'de bir özetlenir: sayı çok ya da toplam süre uzunsa günlüğe
     * yazılır. Sorgular ana ekranın arayüz iş parçacığında çalıştığı için dokunuşları
     * geciktirip geciktirmediği buradan görülür.
     */
    fun flushLauncherStats(now: Long) {
        if (launcherScans == 0 || now - launcherStatSince < 5000) return
        if (launcherScans >= 10 || launcherScanMs >= 200) {
            EventLog.log(
                service, EventLog.SLOW, "ana ekran", null,
                "$launcherScans tarama / ${(now - launcherStatSince) / 1000} sn, toplam $launcherScanMs ms", null, "",
            )
        }
        launcherScans = 0
        launcherScanMs = 0
    }

    companion object {
        /** Sıkı modda korunan ekranların sahibi olan paketler. */
        @JvmField
        val SETTINGS_PKGS = setOf(
            "com.android.settings", "com.miui.securitycenter", "com.xiaomi.misettings",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.miui.packageinstaller", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.samsung.android.lool",
        )

        /**
         * Ayar ekranlarında tehlikeli düğmeler. Yalnızca görünen ve metni tam olarak bu olan (ya
         * da bununla başlayan) bir düğme sayılır; "Pil kullanımı" gibi metinler yanlışlıkla eşleşmesin.
         */
        private val SETTINGS_DANGER = listOf(
            "Kaldır", "Uninstall", "Durmaya zorla", "Zorla durdur", "Force stop", "Durdur", "Stop",
            "Devre dışı bırak", "Disable", "Kapat", "Turn off", "Verileri temizle", "Clear data",
            "Depolamayı temizle", "Clear storage", "Tümünü temizle", "Clear all",
        )

        /** Kaldırma iletişim kutusunda geçen sözcükler (metnin içinde aranır). */
        private val UNINSTALL_WORDS = listOf("kaldır", "uninstall", "silinsin", "delete")

        /** Ayarların kendi kaldırma onay kutusu (düğmesi "Tamam" olabilir): onay cümlesi aranır. */
        private val SETTINGS_CONFIRM = listOf("kaldırılsın", "kaldırmak istiyor", "kaldırmak ister", "uninstall this")

        @JvmField
        val INSTALLER_PKGS = setOf(
            "com.android.packageinstaller", "com.google.android.packageinstaller", "com.miui.packageinstaller",
        )

        @JvmStatic
        fun isLauncher(pkg: String): Boolean = pkg.contains("launcher") || pkg == "com.miui.home"

        /** Sıkı modun baktığı paket mi: ayarlar, kurulum aracı, ana ekran. */
        @JvmStatic
        fun isGuarded(pkg: String): Boolean = SETTINGS_PKGS.contains(pkg) || isLauncher(pkg)

        @JvmStatic
        fun isInstaller(pkg: String): Boolean = INSTALLER_PKGS.contains(pkg)

        /**
         * Ekranda görünen bir görünümün metni / açıklaması [text]'i içeriyorsa (exact: metin tam
         * olarak bu ya da bununla başlıyorsa) o metni (yoksa açıklamasını) döndürür. Gizli
         * görünümler sayılmaz.
         */
        @JvmStatic
        fun visibleMatch(root: AccessibilityNodeInfo, text: String, exact: Boolean): String? {
            val found = root.findAccessibilityNodeInfosByText(text) ?: return null
            for (n in found) {
                if (!n.isVisibleToUser) continue
                if (exact && !startsWithWord(n.text, text) && !startsWithWord(n.contentDescription, text)) continue
                val t = n.text ?: n.contentDescription
                return t?.toString() ?: text
            }
            return null
        }

        /** "Kaldır" → "Kaldır", "KALDIR", "Kaldır (12 MB)" evet; "Pil kullanımı" hayır. */
        @JvmStatic
        fun startsWithWord(value: CharSequence?, word: String): Boolean {
            if (value == null) return false
            val v = value.toString().trim()
            if (!v.regionMatches(0, word, 0, word.length, ignoreCase = true)) {
                // Türkçe büyük harf: "KALDIR" ile "Kaldır" (ı / I) eşleşsin.
                val tr = Locale("tr")
                if (!v.lowercase(tr).startsWith(word.lowercase(tr))) return false
            }
            return v.length == word.length || !Character.isLetter(v[word.length])
        }

        @JvmStatic
        fun eventText(e: AccessibilityEvent): String {
            val sb = StringBuilder()
            for (t in e.text) {
                if (t == null) continue
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(t)
            }
            if (sb.isEmpty() && e.contentDescription != null) sb.append(e.contentDescription)
            return sb.toString()
        }
    }
}
