package com.volkan.core

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * Sıkı mod koruması. Her uygulamanın servisi (VOCD, VOC2) kendi örneğini kullanır; uygulama adı
 * ve işaret metni o uygulamanın kaynaklarından gelir.
 *
 * Yalnızca dört ekran korunur, her biri yapısal olarak tanınır (GuardRules):
 * 1. kendi uygulama bilgisi sayfası,
 * 2. kendi erişilebilirlik servisinin ayrıntı sayfası (liste sayfası değil),
 * 3. kendi cihaz yöneticisini kaldırma ekranı (DeviceAdminAdd, yönetici etkinken),
 * 4. kurulum aracının kaldırma iletişim kutusu.
 *
 * Ana ekran hiç taranmaz: cihaz yöneticisi etkinken ana ekrandan kaldırma sistemde takılır.
 * Tarama olay güdümlüdür: yalnızca ayar / kurulum / izin paketlerinin pencere ve içerik
 * değişimlerinde, önce uygulama adıyla tek bir sorgu; ad yoksa başka sorgu yapılmaz.
 *
 * Tehlikeli ekran tanındığı an, önceden eklenmiş gizli tam ekran katman görünür olur ve
 * dokunuşları yutar (onay düğmesine basılamaz); ardından geri ve ana ekran tuşuna basılır.
 * Katman tehlikeli ekran görünür kaldıkça durur.
 */
class GuardEngine(private val service: AccessibilityService, private val handler: Handler) {
    private val appName: String = service.getString(R.string.app_name)
    private val marker: String = service.getString(R.string.guard_marker)
    private val ownPkg: String = service.packageName
    private val adminComponent = ComponentName(service, GuardAdminReceiver::class.java)

    private var wm: WindowManager? = null
    private var overlay: View? = null
    private var overlayShown = false
    private var shownAt = 0L
    private var lastActionAt = Long.MIN_VALUE / 2
    private var lastToastAt = Long.MIN_VALUE / 2
    private var lastLogAt = Long.MIN_VALUE / 2
    private var lastLogRule: String? = null

    private var lastObserveAt = Long.MIN_VALUE / 2
    private var checkPending = false
    private var checkDueAt = 0L
    private var lastCheckAt = Long.MIN_VALUE / 2
    private val check = Runnable {
        checkPending = false
        runCheck()
    }

    /** Paket → son pencere sınıf adı (TYPE_WINDOW_STATE_CHANGED). */
    private val lastClassOf = HashMap<String, String>()

    fun classOf(pkg: String?): String? = pkg?.let { lastClassOf[it] }

    /** Servis bağlanınca: katman penceresini gizli olarak ekle (tanınınca bir karede açılsın). */
    fun attach(windowManager: WindowManager?) {
        wm = windowManager
        if (windowManager == null || overlay != null) return
        try {
            val v = createOverlay()
            v.visibility = View.GONE
            windowManager.addView(v, overlayParams(touchable = false))
            overlay = v
        } catch (e: RuntimeException) {
            overlay = null
        }
    }

    fun detach() {
        handler.removeCallbacks(check)
        checkPending = false
        val v = overlay ?: return
        overlay = null
        overlayShown = false
        try {
            wm?.removeView(v)
        } catch (ignored: RuntimeException) {
        }
    }

    /** Servisin her olayı buradan geçer. */
    fun onEvent(event: AccessibilityEvent) {
        val pkgCs = event.packageName
        val pkg = pkgCs?.toString()
        val type = event.eventType
        if (pkg != null && type == AccessibilityEvent.TYPE_VIEW_CLICKED && GuardRules.isLauncher(pkg)) {
            // 2.1 teşhisi: ana ekrandaki dokunuşlar (koruma artık ana ekranı taramıyor).
            EventLog.log(service, EventLog.TAP, pkg, event.className, "ana ekran dokunuşu", eventText(event), "")
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastObserveAt > OBSERVE_MS) {
            // Gecikme sayaçlarının ilerlemesini kaydet (yeniden başlatmaya dayanıklılık).
            lastObserveAt = now
            Vault.observeTimers(service)
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != null) {
            noteClass(pkg, event.className)
            installerPause.onWindow(pkg, ownPkg, now)
        }
        if (!Vault.isStrictActive(service)) {
            if (overlayShown) hideOverlay()
            return
        }
        val stateChange = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val relevant = GuardRules.isGuardedPkg(pkg) || (pkg == null && stateChange) || overlayShown
        if (!relevant) return
        // Pencere değişimi hemen; içerik değişimi (sayfa yükleniyor, kaydırma) en sık 150 ms'de bir.
        val delay = if (stateChange) 0L else maxOf(0L, lastCheckAt + CONTENT_THROTTLE_MS - SystemClock.uptimeMillis())
        schedule(delay)
    }

    private fun schedule(delayMs: Long) {
        val due = SystemClock.uptimeMillis() + delayMs
        if (checkPending && checkDueAt <= due) return
        handler.removeCallbacks(check)
        checkPending = true
        checkDueAt = due
        handler.postDelayed(check, delayMs)
    }

    private fun noteClass(pkg: String, cls: CharSequence?) {
        if (lastClassOf.size > 64) lastClassOf.clear()
        lastClassOf[pkg] = cls?.toString() ?: ""
        if (GuardRules.isGuardedPkg(pkg)) EventLog.window(service, pkg, cls)
    }

    // ---------------------------------------------------------------- tarama

    private class Hit(val pkg: String, val rule: String, val text: String?)

    private fun runCheck() {
        lastCheckAt = SystemClock.uptimeMillis()
        if (!Vault.isStrictActive(service)) {
            if (overlayShown) hideOverlay()
            return
        }
        var hit: Hit? = null
        val windows: List<AccessibilityWindowInfo> = try {
            service.windows
        } catch (e: RuntimeException) {
            emptyList()
        }
        for (wi in windows) {
            // Uygulama pencereleri genelde 1-3 tane; kimlik önbelleği tutulmaz (kimlikler yeniden
            // kullanılırsa korunan bir pencere atlanabilirdi).
            if (wi.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = wi.root ?: continue
            val pkg = root.packageName?.toString() ?: continue
            if (!GuardRules.isGuardedPkg(pkg)) continue
            hit = match(root, pkg, wi)
            if (hit != null) break
        }
        if (windows.isEmpty()) {
            val root = service.rootInActiveWindow
            val pkg = root?.packageName?.toString()
            if (root != null && pkg != null && GuardRules.isGuardedPkg(pkg)) hit = match(root, pkg, null)
        }

        val now = SystemClock.uptimeMillis()
        if (hit != null) {
            block(hit, now)
        } else if (overlayShown && now - shownAt >= MIN_OVERLAY_MS) {
            hideOverlay()
        }
        // Katman açıkken ekranı izlemeye devam et: tehlikeli ekran kapanınca kalksın.
        if (overlayShown) schedule(WATCH_MS)
    }

    /** Bu pencere korunan dört ekrandan biri mi? */
    private fun match(root: AccessibilityNodeInfo, pkg: String, wi: AccessibilityWindowInfo?): Hit? {
        // Tek sorgu: ekranda uygulamanın adı yoksa başka hiçbir şeye bakılmaz.
        val names = root.findAccessibilityNodeInfosByText(appName)?.filter { it.isVisibleToUser }.orEmpty()
        val windowTitle = wi?.title?.toString()
        val titled = GuardRules.isExactName(windowTitle, appName)
        if (names.isEmpty() && !titled) return null
        val cls = lastClassOf[pkg]

        // 4. Kurulum aracının kaldırma iletişim kutusu.
        if (GuardRules.isInstaller(pkg)) {
            if (installerPause.active(SystemClock.elapsedRealtime())) return null // kendi güncellemesi
            if (GuardRules.isUninstallClass(cls)) return Hit(pkg, "kaldırma (sınıf)", GuardRules.simpleName(cls))
            for (w in UNINSTALL_WORDS) visibleMatch(root, w, false)?.let { return Hit(pkg, "kaldırma (metin: $w)", it) }
            return null
        }

        // 3. Cihaz yöneticisini kaldırma ekranı: yalnızca yönetici etkinken (etkinleştirme serbest).
        if (GuardRules.isDeviceAdminClass(cls)) {
            // Etkinleştirmeden hemen sonra aynı ekran bir an "etkin" görünür: kullanıcı atılmasın.
            val justEnabled = SystemClock.elapsedRealtime() - adminEnabledAt < ADMIN_SETTLE_MS
            return if (isAdminActive() && !justEnabled) Hit(pkg, "yönetici kaldırma", GuardRules.simpleName(cls)) else null
        }

        // 1 ve 2: sayfanın başlığı uygulamanın adı olmalı. Listelerde ad tıklanabilir bir satırdır;
        // ayrıntı sayfasında başlık tıklanamaz ve üst bölgededir.
        if (!titled && names.none { isTitle(it, root, wi) }) return null

        // 2. Erişilebilirlik ayrıntı sayfası: servis açıklaması (uygulamanın kendi metni, dilden
        // bağımsız). Açıklama sayfanın altında kalıp görünmüyor olabilir; ağaçta olması yeter
        // (liste sayfası yukarıdaki başlık kuralıyla zaten elendi). Sınıf adı da ipucu.
        root.findAccessibilityNodeInfosByText(marker)?.firstOrNull()?.let {
            return Hit(pkg, "erişilebilirlik sayfası", it.text?.toString())
        }
        if (GuardRules.simpleName(cls).contains("Accessibility", ignoreCase = true)) {
            return Hit(pkg, "erişilebilirlik sayfası (sınıf)", GuardRules.simpleName(cls))
        }

        // 1. Uygulama bilgisi: önce sınıf adı, sonra düğme kimlikleri, en son düğme metinleri.
        if (GuardRules.isAppInfoClass(cls)) return Hit(pkg, "uygulama bilgisi (sınıf)", GuardRules.simpleName(cls))
        for (id in GuardRules.APP_INFO_BUTTON_IDS) {
            val found = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
            if (found != null && found.any { it.isVisibleToUser }) return Hit(pkg, "uygulama bilgisi (kimlik: $id)", null)
        }
        for (w in SETTINGS_DANGER) visibleMatch(root, w, true)?.let { return Hit(pkg, "uygulama bilgisi (metin: $w)", it) }
        for (w in SETTINGS_CONFIRM) visibleMatch(root, w, false)?.let { return Hit(pkg, "kaldırma onayı (metin)", it) }
        return null
    }

    /** Ad düğümü sayfa başlığı mı: üst bölgede ve tıklanabilir bir satırın parçası değil. */
    private fun isTitle(n: AccessibilityNodeInfo, root: AccessibilityNodeInfo, wi: AccessibilityWindowInfo?): Boolean {
        if (!GuardRules.isExactName(n.text, appName) && !GuardRules.isExactName(n.contentDescription, appName)) return false
        val win = Rect()
        if (wi != null) wi.getBoundsInScreen(win) else root.getBoundsInScreen(win)
        val b = Rect()
        n.getBoundsInScreen(b)
        if (!GuardRules.inTitleRegion(b.top, win.top, win.height())) return false
        var p: AccessibilityNodeInfo? = n
        for (i in 0 until 4) {
            if (p == null) break
            if (p.isClickable) return false
            p = p.parent
        }
        return true
    }

    private fun isAdminActive(): Boolean = try {
        service.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(adminComponent) == true
    } catch (e: RuntimeException) {
        false
    }

    // ---------------------------------------------------------------- engelleme

    private fun block(hit: Hit, now: Long) {
        val fresh = !overlayShown
        showOverlay(now)
        if (fresh || hit.rule != lastLogRule || now - lastLogAt > 3000) {
            lastLogAt = now
            lastLogRule = hit.rule
            EventLog.log(service, EventLog.GUARD, hit.pkg, lastClassOf[hit.pkg], hit.rule, hit.text, "katman + geri + ana ekran")
        }
        // Kısıtlama yalnızca tuşlar ve bildirim için; tanıma ve katman her seferinde.
        if (now - lastActionAt >= ACTION_MIN_MS) {
            lastActionAt = now
            // Önce geri: açılan menü ya da onay kutusu kapanır. Ardından ana ekran.
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            handler.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 150)
        }
        if (now - lastToastAt > 5000) {
            lastToastAt = now
            Toast.makeText(service, service.getString(R.string.guard_toast, appName), Toast.LENGTH_LONG).show()
        }
    }

    private fun showOverlay(now: Long) {
        val v = overlay ?: run {
            attach(wm)
            overlay
        } ?: return
        if (!overlayShown) shownAt = now
        overlayShown = true
        try {
            v.visibility = View.VISIBLE
            wm?.updateViewLayout(v, overlayParams(touchable = true))
        } catch (e: RuntimeException) {
            overlay = null
            overlayShown = false
        }
    }

    private fun hideOverlay() {
        overlayShown = false
        val v = overlay ?: return
        try {
            v.visibility = View.GONE
            wm?.updateViewLayout(v, overlayParams(touchable = false))
        } catch (e: RuntimeException) {
            overlay = null
        }
    }

    private fun createOverlay(): View {
        val ui = ContextThemeWrapper(service, R.style.Theme_C2MKilit_Overlay)
        val density = service.resources.displayMetrics.density
        fun dp(v: Int) = Math.round(v * density)
        val root = FrameLayout(ui)
        root.setBackgroundColor(ui.getColor(R.color.overlay_bg))
        // Tıklanabilir kök dokunuşu kendisi tüketir: alttaki onay düğmesine geçmez.
        root.isClickable = true
        val col = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        col.addView(ImageView(ui).apply {
            setImageResource(R.drawable.ic_block)
            setColorFilter(ui.getColor(R.color.overlay_error))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        col.addView(TextView(ui).apply {
            setText(R.string.core_guard_overlay_title)
            setTextColor(ui.getColor(R.color.overlay_on_bg))
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
        })
        col.addView(TextView(ui).apply {
            text = service.getString(R.string.guard_toast, appName)
            setTextColor(ui.getColor(R.color.overlay_muted))
            textSize = 16f
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        root.addView(col, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
        ))
        return root
    }

    private fun overlayParams(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            windowAnimations = 0
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(WindowInsets.Type.systemBars())
        }
    }

    companion object {
        /** İçerik değişimlerinde iki tarama arası en kısa süre. */
        private const val CONTENT_THROTTLE_MS = 150L
        /** Gecikme sayaçlarının kaydedilme aralığı. */
        private const val OBSERVE_MS = 60_000L
        /** Katman açıkken ekranın yeniden denetlenme aralığı. */
        private const val WATCH_MS = 200L
        /** Katman en az bu kadar açık kalır (yanıp sönmesin). */
        private const val MIN_OVERLAY_MS = 400L
        /** Geri / ana ekran tuşlarına en sık bu aralıkla basılır. */
        private const val ACTION_MIN_MS = 600L
        /** Cihaz yöneticisi etkinleştikten sonra DeviceAdminAdd ekranının kapanması için süre. */
        private const val ADMIN_SETTLE_MS = 5_000L

        @Volatile
        private var adminEnabledAt = Long.MIN_VALUE / 2

        /** GuardAdminReceiver.onEnabled çağırır. */
        @JvmStatic
        fun noteAdminEnabled() {
            adminEnabledAt = SystemClock.elapsedRealtime()
        }

        /** Güncelleme kurulurken kurulum aracı kuralı beklemede (yalnızca kendi güncellemesi için). */
        private val installerPause = GuardRules.InstallerPause()

        /** Updater.install çağırır: kurulum aracından çıkılınca ya da 3 dk sonra biter. */
        @JvmStatic
        fun pauseInstallerForUpdate() = installerPause.start(SystemClock.elapsedRealtime())

        /** Servis yeniden bağlandı (yeni sürüm açıldı): bekleme biter. */
        @JvmStatic
        fun endInstallerPause() = installerPause.stop()

        /**
         * Son çare: telefon diline bağlı düğme metinleri (yalnızca başlık kuralı tuttuysa ve sınıf
         * adı / düğme kimliği bilinmiyorsa). Tam olarak bu metin ya da bununla başlayan düğme.
         */
        private val SETTINGS_DANGER = listOf(
            "Kaldır", "Uninstall", "Durmaya zorla", "Zorla durdur", "Force stop",
            "Devre dışı bırak", "Disable", "Verileri temizle", "Clear data",
            "Depolamayı temizle", "Clear storage",
        )

        /** Kurulum aracında, sınıf adı tanınmazsa kaldırma iletişim kutusunun sözcükleri. */
        private val UNINSTALL_WORDS = listOf("kaldır", "uninstall", "silinsin", "delete")

        /** Ayarların kendi kaldırma onayı (düğmesi "Tamam" olabilir): onay cümlesi. */
        private val SETTINGS_CONFIRM = listOf("kaldırılsın", "kaldırmak istiyor", "kaldırmak ister", "uninstall this")

        @JvmStatic
        fun isLauncher(pkg: String): Boolean = GuardRules.isLauncher(pkg)

        /**
         * Ekranda görünen bir görünümün metni / açıklaması [text]'i içeriyorsa (exact: metin tam
         * olarak bu ya da bununla başlıyorsa) o metni (yoksa açıklamasını) döndürür.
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
