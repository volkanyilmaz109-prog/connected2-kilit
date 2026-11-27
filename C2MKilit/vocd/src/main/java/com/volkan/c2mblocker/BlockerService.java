package com.volkan.c2mblocker;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Browser;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;

import com.volkan.core.EventLog;
import com.volkan.core.GuardEngine;
import com.volkan.core.Vault;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * VOCD'nin erişilebilirlik servisi. İki işi var:
 *
 * 1. Tarayıcının adres çubuğunda engelli listedeki bir site görünürse sayfanın üstüne tam ekran
 *    engel katmanı koyar ve sekmeyi güvenli bir sayfaya yönlendirir.
 * 2. Sıkı mod açıkken VOCD'nin uygulama bilgisi / erişilebilirlik sayfası veya kaldırma ekranı
 *    açılırsa ana ekrana döndürür (GuardEngine, :core).
 *
 * connected2.me kilidi ayrı uygulamada: VOC2 (C2LockService).
 *
 * Sınıf adı 4.0'dan beri aynı (com.volkan.c2mblocker.BlockerService): değişirse güncellemeden
 * sonra erişilebilirlik servisi kapalı görünür ve yeniden açmak gerekir.
 *
 * Erişilebilirlik overlay'i (TYPE_ACCESSIBILITY_OVERLAY) "diğer uygulamaların üzerinde
 * göster" iznine ihtiyaç duymaz; servis açık olduğu sürece sistem onu ayakta tutar.
 */
public class BlockerService extends AccessibilityService {

    public static final String KEY_SITES_ON = "sites_on";

    /** Engelli siteden sonra tarayıcının aynı sekmede açacağı adres. */
    private static final String SAFE_URL = "https://www.google.com/";

    /** Tarayıcı paketi → adres çubuğunun view id'leri (paket önekisiz). */
    private static final Map<String, String[]> BROWSERS = new HashMap<>();

    static {
        String[] chromium = {"url_bar"};
        for (String p : new String[]{
                "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
                "org.chromium.chrome", "com.brave.browser", "com.brave.browser_beta",
                "com.microsoft.emmx", "com.vivaldi.browser", "com.kiwibrowser.browser",
                "com.google.android.apps.chrome"}) {
            BROWSERS.put(p, chromium);
        }
        String[] firefox = {"mozac_browser_toolbar_url_view", "url_bar_title"};
        BROWSERS.put("org.mozilla.firefox", firefox);
        BROWSERS.put("org.mozilla.firefox_beta", firefox);
        BROWSERS.put("org.mozilla.fenix", firefox);
        BROWSERS.put("org.mozilla.focus", new String[]{"mozac_browser_toolbar_url_view", "display_url"});
        BROWSERS.put("com.sec.android.app.sbrowser", new String[]{"location_bar_edit_text"});
        BROWSERS.put("com.sec.android.app.sbrowser.beta", new String[]{"location_bar_edit_text"});
        String[] opera = {"url_field"};
        BROWSERS.put("com.opera.browser", opera);
        BROWSERS.put("com.opera.mini.native", opera);
        BROWSERS.put("com.opera.gx", opera);
        BROWSERS.put("com.mi.globalbrowser", new String[]{"url", "search_hint"});
        BROWSERS.put("com.android.browser", new String[]{"url", "search_hint"});
        BROWSERS.put("com.yandex.browser", new String[]{"bro_omnibar_address_title_text"});
        BROWSERS.put("com.duckduckgo.mobile.android", new String[]{"omnibarTextInput"});
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    /** Sıkı mod koruması (ortak, :core). */
    private GuardEngine guard;

    private boolean refreshPending;
    /** Bekleyen yenilemenin çalışacağı an; daha erken isteyen olay onu öne çekebilir. */
    private long refreshDueAt;
    /** Son sıkı mod taramasından beri pencere / iletişim kutusu değişti mi. */
    private boolean windowStateChanged = true;
    private long lastGuardScanAt;
    /** Sıkı mod taramaları arası en kısa süre; kaldırma menüsü açılır açılmaz yakalansın. */
    private static final long GUARD_MIN_MS = 150;
    /** Pencere kimliği → paket. İlgisiz uygulamaların ağacı her yenilemede istenmesin. */
    private final Map<Integer, String> windowPkg = new HashMap<>();

    private String lastBlockedHost;
    private long lastSiteBlockAt;
    /** Genel ağaç taraması (bilinen adres çubuğu yokken) tarayıcı başına en sık bu aralıkla. */
    private static final long GENERIC_SCAN_MS = 400;
    /** Engelli site açıkken tarayıcının üstünü kaplayan tam ekran katman. */
    private View siteBlockView;
    private TextView siteBlockHostView;
    private String siteBlockHost;
    /** Katmanı tetikleyen tarayıcı ve şu an öndeki uygulama (pencere değişim olaylarından). */
    private String siteBlockPkg;
    private String foregroundPkg;
    private long siteBlockShownAt;
    /** Bu yenilemede: bir tarayıcı görüldü mü, adresi okundu mu, engelli site bulundu mu. */
    private boolean browserSeen;
    private boolean siteEvaluated;
    private boolean siteHit;
    private String lastScanPkg;
    private long lastScanAt;
    /** Son yenilemenin başladığı an; tarayıcının sıradan içerik olayları buna göre kısıtlanır. */
    private long lastRefreshAt = Long.MIN_VALUE / 2;
    /**
     * Tarayıcıda kaydırma sürekli içerik olayı üretir. Adres değişmediyse yenileme en sık bu
     * aralıkla yapılır (kısıtlama: ertelenmez). Sayfa / adres değişimi beklemeden işlenir.
     */
    private static final long BROWSER_THROTTLE_MS = 120;
    /** Yenileme sayacı (olay günlüğü, 5 sn'lik pencere): olay ve yenileme sayıları. */
    private long statSince;
    private int statEvents;
    private int statBrowserEvents;
    private int statRefreshes;
    private int statBrowserRefreshes;
    /** Ekran yoğunluğu; her dp() çağrısında kaynaklara gidilmesin. */
    private float density;
    /** Varsayılan klavye (Settings.Secure); en sık 5 sn'de bir okunur. */
    private String cachedIme;
    private long cachedImeAt = Long.MIN_VALUE / 2;
    private long lastSlowLogAt;
    private long guardMsThisRefresh;

    /** Ayarlar ekranındaki "Son okunan adres" kartı için (maskeli). */
    public static volatile String siteDebug;
    public static volatile long siteDebugAt;

    private final Runnable refreshRunnable = () -> {
        refreshPending = false;
        refresh();
    };

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        density = getResources().getDisplayMetrics().density;
        guard = new GuardEngine(this, handler);
        // Güncelleme kurulduysa servis yeniden bağlanır: kurulum için açılan serbest süreyi kapat.
        Vault.endUpdateGraceIfAny(this);
        // Site listesi (77 bin satır olabilir) arka planda yüklensin; bitince ekran yeniden taransın.
        SiteBlocklist.preload(this, () -> handler.post(() -> scheduleRefresh(0)));
        scheduleRefresh(0);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (guard == null) return;
        CharSequence pkg = event.getPackageName();
        int type = event.getEventType();
        statEvents++;
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != null) {
            noteForeground(pkg.toString());
            noteWindowClass(pkg.toString(), event.getClassName());
        }
        guard.onEvent(event);
        boolean stateChange = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED;
        if (stateChange) windowStateChanged = true;
        // Her uygulamanın her olayında hızlı tarama yapmak ana ekranı ve son uygulamalar ekranını
        // yavaşlatıyordu (sorgular o uygulamanın arayüz iş parçacığında çalışır; dokunuşlar
        // kaçıyordu). Hızlı tarama yalnızca tarayıcılar ve açık bir engel katmanı için.
        long delay;
        String p = pkg != null ? pkg.toString() : null;
        if (p != null && isBrowser(p)) {
            statBrowserEvents++;
            // Sayfa / pencere değişti ya da bir metin (adres) değişti: hemen bak. Kaydırma gibi
            // diğer içerik olayları en sık BROWSER_THROTTLE_MS'de bir; her biri tarayıcının
            // arayüz iş parçacığında ağaç sorgusu demek.
            boolean urgent = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    || (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    && (event.getContentChangeTypes() & AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT) != 0);
            delay = urgent ? 16
                    : Math.max(16, lastRefreshAt + BROWSER_THROTTLE_MS - SystemClock.uptimeMillis());
        } else if (p != null && GuardEngine.isGuarded(p) && Vault.isStrictActive(this)) {
            delay = 40; // ana ekran / ayarlar / kaldırma ekranı: silme koruması gecikmesin
        } else if (siteBlockView != null) {
            delay = 16; // engel katmanı açık: başka uygulamaya geçilince hemen kalksın
        } else if (stateChange) {
            delay = 60;
        } else {
            // İlgisiz bir uygulamanın içerik olayı (video arayüzü, animasyon): boşa pil harcamasın.
            return;
        }
        requestRefresh(delay);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        density = getResources().getDisplayMetrics().density;
    }

    /**
     * Throttle: bekleyen yenileme varsa ertelenmez (animasyon boyunca yağan olaylar onu sürekli
     * ileri itmesin), yalnızca daha erken isteyen bir olay onu öne çeker.
     */
    private void requestRefresh(long delayMs) {
        long due = SystemClock.uptimeMillis() + delayMs;
        if (refreshPending && refreshDueAt <= due) return;
        scheduleRefresh(delayMs);
    }

    private void scheduleRefresh(long delayMs) {
        handler.removeCallbacks(refreshRunnable);
        refreshPending = true;
        refreshDueAt = SystemClock.uptimeMillis() + delayMs;
        handler.postDelayed(refreshRunnable, delayMs);
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void refresh() {
        long startedAt = SystemClock.uptimeMillis();
        lastRefreshAt = startedAt;
        guardMsThisRefresh = 0;
        refreshInner();
        long took = SystemClock.uptimeMillis() - startedAt;
        if (took >= 120 && startedAt - lastSlowLogAt > 3000) {
            lastSlowLogAt = startedAt;
            EventLog.INSTANCE.log(this, EventLog.SLOW, foregroundPkg, null,
                    "yenileme " + took + " ms (koruma " + guardMsThisRefresh + " ms)", null, "");
        }
        statRefreshes++;
        if (browserSeen) statBrowserRefreshes++;
        flushRefreshStats(startedAt);
    }

    /**
     * Yenileme sayacı: 5 sn'lik pencerede gelen olay ve yapılan yenileme sayısı. Tarayıcıda
     * kaydırırken ne kadar tarama yapıldığını ölçmek için; yalnızca sayı yüksekse yazılır.
     */
    private void flushRefreshStats(long now) {
        if (statSince == 0) statSince = now;
        if (now - statSince < 5000) return;
        if (statRefreshes >= 10) {
            EventLog.INSTANCE.log(this, EventLog.INFO, foregroundPkg, null, "yenileme sayacı",
                    null, (now - statSince) / 1000 + " sn: " + statEvents + " olay (tarayıcı "
                            + statBrowserEvents + "), " + statRefreshes + " yenileme (tarayıcıda "
                            + statBrowserRefreshes + ")");
        }
        statSince = now;
        statEvents = 0;
        statBrowserEvents = 0;
        statRefreshes = 0;
        statBrowserRefreshes = 0;
    }

    private void shutdown() {
        refreshPending = false;
        handler.removeCallbacksAndMessages(null);
        removeSiteBlock();
    }

    // ---------------------------------------------------------------- ana döngü

    private void refreshInner() {
        boolean strict = Vault.isStrictActive(this);
        boolean sites = SiteBlocklist.isEnabled(this);
        long nowMs = SystemClock.uptimeMillis();
        // Sıkı mod ekranın tamamında metin arar: pencere değişince hemen, yoksa en sık 150 ms'de bir.
        boolean guardNow = strict && (windowStateChanged || nowMs - lastGuardScanAt >= GUARD_MIN_MS);
        if (guardNow) {
            windowStateChanged = false;
            lastGuardScanAt = nowMs;
        }
        browserSeen = false;
        siteEvaluated = false;
        siteHit = false;

        List<AccessibilityWindowInfo> windows;
        try {
            windows = getWindows();
        } catch (RuntimeException e) {
            windows = Collections.emptyList();
        }

        // Bölünmüş ekranda tarayıcı aktif pencere olmayabilir; tüm pencerelere bak.
        for (AccessibilityWindowInfo wi : windows) {
            int type = wi.getType();
            if (type != AccessibilityWindowInfo.TYPE_APPLICATION && type != AccessibilityWindowInfo.TYPE_SYSTEM) {
                continue;
            }
            String knownPkg = windowPkg.get(wi.getId());
            if (knownPkg != null && !isInteresting(knownPkg, guardNow, sites)) continue;
            AccessibilityNodeInfo root = wi.getRoot();
            if (root == null) continue;
            CharSequence pkg = root.getPackageName();
            if (pkg != null) {
                if (windowPkg.size() > 64) windowPkg.clear();
                windowPkg.put(wi.getId(), pkg.toString());
            }
            if (type == AccessibilityWindowInfo.TYPE_APPLICATION && sites) checkSite(root, pkg);
            if (guardNow) guardMsThisRefresh += guard.timedGuard(root, pkg);
        }

        if (windows.isEmpty()) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return; // geçiş anı; mevcut durumu koru
            CharSequence pkg = root.getPackageName();
            if (guardNow) guardMsThisRefresh += guard.timedGuard(root, pkg);
            if (sites) checkSite(root, pkg);
        }

        updateSiteBlock(sites);
        guard.flushLauncherStats(nowMs);
    }

    /** Bu pencerenin ağacını okumak gerekiyor mu: tarayıcı ya da sıkı modun koruduğu ekran. */
    private boolean isInteresting(String pkg, boolean guardNow, boolean sites) {
        if (sites && isBrowser(pkg)) return true;
        return guardNow && GuardEngine.isGuarded(pkg);
    }

    private boolean isBrowser(String pkg) {
        return BROWSERS.containsKey(pkg) || BrowserApps.isBrowser(this, pkg);
    }

    /** Pencere değişimi: sınıf adını sakla ve korunan paketlerde günlüğe yaz. */
    private void noteWindowClass(String pkg, CharSequence cls) {
        guard.noteClass(pkg, cls);
        if (GuardEngine.isGuarded(pkg) || GuardEngine.isInstaller(pkg)) {
            EventLog.INSTANCE.window(this, pkg, cls);
        }
    }

    // ---------------------------------------------------------------- site engelleme

    private void checkSite(AccessibilityNodeInfo root, CharSequence pkgCs) {
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        String[] ids = BROWSERS.get(pkg);
        if (ids == null && !BrowserApps.isBrowser(this, pkg)) return;
        browserSeen = true;
        StringBuilder dbg = new StringBuilder(pkg);
        if (ids != null) {
            int found = 0;
            for (String id : ids) {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
                if (nodes == null) continue;
                for (AccessibilityNodeInfo n : nodes) {
                    found++;
                    siteEvaluated = true;
                    String host = blockedHostIn(n, dbg, id);
                    if (host != null) {
                        recordSiteDebug(dbg.append("\n→ engellendi: ").append(EventLog.INSTANCE.maskHost(host)));
                        blockSite(root, pkg, host);
                        return;
                    }
                }
            }
            if (found > 0) {
                // Bilinen adres çubuğu bulundu ve değerlendirildi: genel ağaç taramasına gerek yok.
                recordSiteDebug(dbg.append("\n→ listede eşleşme yok"));
                return;
            }
            dbg.append("\nBilinen adres çubuğu (").append(String.join(", ", ids)).append(") yok");
        }
        // Bilinen kimlikler tutmadıysa (tarayıcı güncellenmiş, ya da listede olmayan bir tarayıcı)
        // adres çubuğuna benzeyen tüm alanlara bak. Ağaç taraması pahalı (en fazla 2500 düğüm,
        // tarayıcının arayüz iş parçacığında); tarayıcı başına seyrek yap.
        long now = SystemClock.uptimeMillis();
        if (pkg.equals(lastScanPkg) && now - lastScanAt < GENERIC_SCAN_MS) return;
        lastScanPkg = pkg;
        lastScanAt = now;
        siteEvaluated = true;
        String host = scanForBlockedHost(root, dbg);
        if (host != null) {
            recordSiteDebug(dbg.append("\n→ engellendi: ").append(EventLog.INSTANCE.maskHost(host)));
            blockSite(root, pkg, host);
        } else {
            recordSiteDebug(dbg.append("\n→ listede eşleşme yok"));
        }
    }

    /**
     * Görünümün metni (ya da açıklaması) listedeki bir siteyse alan adını döndürür.
     * Tanılama için ne okunduğunu dbg'ye yazar. Tanılama kartı da olay günlüğü gibi adresi
     * açık yazmaz (bir hatırlatıcıya dönüşmesin): yalnızca yapısal bilgi ve maskeli metin.
     */
    private String blockedHostIn(AccessibilityNodeInfo n, StringBuilder dbg, String label) {
        CharSequence[] texts = {n.getText(), n.getContentDescription()};
        boolean focused = n.isFocused();
        for (CharSequence text : texts) {
            if (text == null || text.length() == 0) continue;
            String raw = text.toString();
            String host = SiteBlocklist.hostOf(raw);
            dbg.append("\n").append(label).append(": \"").append(EventLog.INSTANCE.mask(raw)).append("\"");
            if (focused) {
                dbg.append(" (yazılıyor, atlandı)");
                return null; // kullanıcı adres çubuğuna yazıyor; sayfa açılınca yakalarız
            }
            if (host == null) {
                dbg.append(" → site değil");
                continue;
            }
            if (!SiteBlocklist.isLoaded()) {
                // Liste arka planda yükleniyor; bitince servis yeniden tarar (onServiceConnected).
                SiteBlocklist.matchIfLoaded(this, host);
                dbg.append(" → liste yükleniyor");
                continue;
            }
            if (SiteBlocklist.matchIfLoaded(this, host) != null) return host;
            dbg.append(" → site (").append(EventLog.INSTANCE.maskHost(host)).append("), listede yok");
        }
        return null;
    }

    private String scanForBlockedHost(AccessibilityNodeInfo root, StringBuilder dbg) {
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        int notes = 0;
        while (!stack.isEmpty() && visited++ < 2500) {
            AccessibilityNodeInfo n = stack.pop();
            // WebView'in içi sayfa içeriğidir; oradaki bağlantı metinleri adres çubuğu değil.
            CharSequence cls = n.getClassName();
            if (cls != null && cls.toString().endsWith("WebView")) continue;
            String viewId = n.getViewIdResourceName();
            if (n.isVisibleToUser() && BrowserApps.looksLikeAddressBar(viewId, cls)) {
                String label = viewId != null ? viewId.substring(viewId.indexOf('/') + 1) : String.valueOf(cls);
                StringBuilder local = notes < 4 ? dbg : new StringBuilder();
                int before = local.length();
                String host = blockedHostIn(n, local, label);
                if (local.length() > before) notes++;
                if (host != null) return host;
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) stack.push(c);
            }
        }
        if (notes == 0) dbg.append("\nAdres çubuğuna benzeyen metin bulunamadı");
        return null;
    }

    private static void recordSiteDebug(CharSequence text) {
        siteDebug = text.toString();
        siteDebugAt = System.currentTimeMillis();
    }

    /**
     * Engelli site: tarayıcının üstüne hemen tam ekran katman koy. Katman erişilebilirlik
     * servisinin kendi penceresi olduğu için hiçbir izne takılmaz; MIUI gibi sistemler arka
     * plandan ekran açmayı sessizce engelliyor, eski yöntem (yeni ekran açmak) orada hiç
     * görünmeden başarısız oluyordu. Katman, site önde kaldığı sürece durur.
     */
    private void blockSite(AccessibilityNodeInfo root, String pkg, String host) {
        siteHit = true;
        boolean fresh = siteBlockView == null || !host.equals(siteBlockHost);
        if (fresh) siteBlockShownAt = SystemClock.uptimeMillis();
        siteBlockPkg = pkg;
        foregroundPkg = pkg;
        showSiteBlock(host);

        long now = SystemClock.uptimeMillis();
        if (host.equals(lastBlockedHost) && now - lastSiteBlockAt < 2500) return;
        lastBlockedHost = host;
        lastSiteBlockAt = now;
        if (fresh) SiteBlocklist.countBlock(this);
        EventLog.INSTANCE.log(this, EventLog.SITE, pkg, guard.classOf(pkg), "listede eşleşme",
                EventLog.INSTANCE.maskHost(host), "tam ekran katman");

        // Başka bir uygulamanın içinde açılan Chrome sekmesiyse (Custom Tab) kapat düğmesine bas.
        List<AccessibilityNodeInfo> close = root.findAccessibilityNodeInfosByViewId(pkg + ":id/close_button");
        if (close != null) {
            for (AccessibilityNodeInfo c : close) {
                if (c.isVisibleToUser() && clickNodeOrAncestor(c)) return;
            }
        }
        // Aynı sekmede güvenli bir sayfaya gitmeyi dene (EXTRA_APPLICATION_ID sekmeyi yeniden
        // kullandırır). Sistem izin vermezse katman yine de siteyi kapalı tutar.
        Intent safe = new Intent(Intent.ACTION_VIEW, Uri.parse(SAFE_URL))
                .setPackage(pkg)
                .putExtra(Browser.EXTRA_APPLICATION_ID, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(safe);
        } catch (RuntimeException ignored) {
        }
    }

    /** Yenileme sonunda: engelli site artık önde değilse katmanı kaldır. */
    private void updateSiteBlock(boolean sitesOn) {
        if (siteBlockView == null || siteHit) return;
        if (!sitesOn) {
            hideSiteBlock();
            return;
        }
        // Kullanıcı başka bir uygulamaya geçti (ana ekran, VOCD...): katmanı kaldır.
        if (foregroundPkg != null && siteBlockPkg != null && !foregroundPkg.equals(siteBlockPkg)
                && SystemClock.uptimeMillis() - siteBlockShownAt > 500) {
            hideSiteBlock();
            return;
        }
        // Katmanın altında kalan tarayıcı penceresi listede görünmeyebilir; etkin pencereden oku.
        if (!browserSeen) {
            AccessibilityNodeInfo active = getRootInActiveWindow();
            CharSequence pkg = active != null ? active.getPackageName() : null;
            if (pkg != null && pkg.toString().equals(siteBlockPkg)) {
                checkSite(active, pkg);
                if (siteHit) return;
            }
        }
        // Tarayıcının adresi okundu ve engelli değil (geri gidildi, başka siteye geçildi): kaldır.
        // Okunamadıysa (seyrek tarama sırası gelmedi, pencere görünmüyor) kararı bekle.
        if (browserSeen && siteEvaluated) hideSiteBlock();
    }

    /** Öndeki uygulamayı izle; sistem arayüzü ve klavye ön plan sayılmaz. */
    private void noteForeground(String pkg) {
        // VOCD'nin kendi katman penceresi de olay üretebilir; o ön plan değişimi değil.
        if (pkg.equals("com.android.systemui") || pkg.equals(getPackageName())) return;
        String ime = defaultIme();
        if (ime != null && ime.startsWith(pkg + "/")) return;
        foregroundPkg = pkg;
        if (siteBlockView != null && siteBlockPkg != null && !pkg.equals(siteBlockPkg)) scheduleRefresh(0);
    }

    /** Varsayılan klavye; her pencere değişiminde ayar sağlayıcısına gidilmesin diye 5 sn önbellek. */
    private String defaultIme() {
        long now = SystemClock.uptimeMillis();
        if (now - cachedImeAt > 5000) {
            cachedImeAt = now;
            try {
                cachedIme = android.provider.Settings.Secure.getString(getContentResolver(),
                        android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            } catch (RuntimeException e) {
                cachedIme = null;
            }
        }
        return cachedIme;
    }

    private void showSiteBlock(String host) {
        if (wm == null) return;
        siteBlockHost = host;
        try {
            if (siteBlockView == null) {
                siteBlockView = createSiteBlockView();
                wm.addView(siteBlockView, siteBlockParams());
            }
            siteBlockHostView.setText(host);
        } catch (RuntimeException e) {
            siteBlockView = null;
        }
    }

    private void hideSiteBlock() {
        removeSiteBlock();
    }

    private void removeSiteBlock() {
        if (siteBlockView != null && wm != null) {
            try {
                wm.removeView(siteBlockView);
            } catch (RuntimeException ignored) {
            }
        }
        siteBlockView = null;
        siteBlockHost = null;
        siteBlockPkg = null;
    }

    /**
     * Engel ekranı. Uygulamanın koyu temasıyla (Theme.C2MKilit.Overlay) ve marka renkleriyle
     * çizilir; metinler kaynak dosyasında (strings.xml).
     */
    private View createSiteBlockView() {
        Context ui = new ContextThemeWrapper(this, com.volkan.core.R.style.Theme_C2MKilit_Overlay);
        FrameLayout root = new FrameLayout(ui);
        root.setBackgroundColor(ui.getColor(com.volkan.core.R.color.overlay_bg));
        // Tıklanabilir kök dokunuşu kendisi tüketir: alttaki sayfaya geçmez.
        root.setClickable(true);

        LinearLayout col = new LinearLayout(ui);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(28);
        col.setPadding(pad, pad, pad, pad);

        ImageView icon = new ImageView(ui);
        icon.setImageResource(com.volkan.core.R.drawable.ic_block);
        icon.setColorFilter(ui.getColor(com.volkan.core.R.color.overlay_error));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        col.addView(icon, new LinearLayout.LayoutParams(dp(72), dp(72)));

        TextView title = new TextView(ui);
        title.setText(R.string.site_block_title);
        title.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_on_bg));
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(20);
        col.addView(title, tl);

        siteBlockHostView = new TextView(ui);
        siteBlockHostView.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_muted));
        siteBlockHostView.setTextSize(16);
        siteBlockHostView.setTypeface(Typeface.MONOSPACE);
        siteBlockHostView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hl.topMargin = dp(10);
        col.addView(siteBlockHostView, hl);

        TextView msg = new TextView(ui);
        msg.setText(R.string.site_block_message);
        msg.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_on_bg));
        msg.setTextSize(16);
        msg.setGravity(Gravity.CENTER);
        msg.setLineSpacing(0, 1.3f);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ml.topMargin = dp(16);
        col.addView(msg, ml);

        TextView back = overlayButton(ui, R.string.site_block_back, true);
        back.setOnClickListener(v -> performGlobalAction(GLOBAL_ACTION_BACK));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        bl.topMargin = dp(36);
        col.addView(back, bl);

        TextView home = overlayButton(ui, R.string.site_block_home, false);
        home.setOnClickListener(v -> performGlobalAction(GLOBAL_ACTION_HOME));
        LinearLayout.LayoutParams hb = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        hb.topMargin = dp(12);
        col.addView(home, hb);

        root.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return root;
    }

    /** Uygulamadaki düğmelere benzer: dolgulu (birincil) ya da çerçeveli, yuvarlak köşeli. */
    private TextView overlayButton(Context ui, int text, boolean primary) {
        TextView b = new TextView(ui);
        b.setText(text);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(28));
        if (primary) {
            bg.setColor(ui.getColor(com.volkan.core.R.color.overlay_primary));
            b.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_on_primary));
        } else {
            bg.setColor(Color.TRANSPARENT);
            bg.setStroke(dp(1), ui.getColor(com.volkan.core.R.color.overlay_outline));
            b.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_primary));
        }
        android.content.res.ColorStateList ripple = android.content.res.ColorStateList.valueOf(0x33FFFFFF);
        b.setBackground(new android.graphics.drawable.RippleDrawable(ripple, bg, null));
        return b;
    }

    private WindowManager.LayoutParams siteBlockParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // Odak almaz: geri tuşu tarayıcıya gider, tarayıcı geri gidince katman kalkar.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            // Durum ve gezinme çubukları açık kalsın; ana ekran / geri tuşları çalışsın.
            lp.setFitInsetsTypes(WindowInsets.Type.systemBars());
        }
        return lp;
    }

    private boolean clickNodeOrAncestor(AccessibilityNodeInfo n) {
        for (int i = 0; i < 4 && n != null; i++, n = n.getParent()) {
            if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    private int dp(int v) {
        if (density == 0f) density = getResources().getDisplayMetrics().density;
        return Math.round(v * density);
    }
}
