package com.volkan.voc2;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import com.volkan.core.EventLog;
import com.volkan.core.GuardEngine;
import com.volkan.core.Prefs;
import com.volkan.core.Vault;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * VOC2'nin erişilebilirlik servisi. İki işi var:
 *
 * 1. connected2.me ekrandayken (bölünmüş ekran dahil) alt menüdeki Keşfet (1.) ve Shuffle (3.)
 *    sekmelerinin üstüne dokunmayı yutan bir katman koyar; uygulama bu sekmelerden birinde
 *    açılırsa Sohbet sekmesine geçirir.
 * 2. Sıkı mod açıkken VOC2'nin uygulama bilgisi / erişilebilirlik sayfası veya kaldırma ekranı
 *    açılırsa ana ekrana döndürür (GuardEngine, :core).
 *
 * Site engeli ayrı uygulamada: VOCD. Bu sınıf VOCD 5.0-faz0'daki BlockerService'in C2 kısmıdır;
 * sekmeleri kovalayan katman tasarımı Faz 4'te izinli ekran modeliyle değişecek.
 */
public class C2LockService extends AccessibilityService {

    // Alt menü sırası: 0 = Keşfet, 1 = Sohbet, 2 = Shuffle, 3 = Promote, 4 = Profil
    private static final int TAB_COUNT = 5;
    private static final int[] BLOCKED_TABS = {0, 2};
    private static final int SAFE_TAB = 1;

    /** Yeni konum bu süre boyunca aynı okunursa katman oraya taşınır. */
    private static final long MOVE_SETTLE_MS = 60;
    /** Sekmeler bu süre boyunca hiç okunamazsa katman kaldırılır. */
    private static final long HIDE_SETTLE_MS = 300;
    private static final long PLACEMENT_CHECK_MS = 250;
    private static final long SETTLE_BEFORE_CHECK_MS = 200;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    /** Sıkı mod koruması (ortak, :core). */
    private GuardEngine guard;
    private final View[] overlays = new View[BLOCKED_TABS.length];
    private final Rect[] overlayRects = new Rect[BLOCKED_TABS.length];
    private final boolean[] overlayVisible = new boolean[BLOCKED_TABS.length];

    // Katman penceresinin sistem tarafından kaydırılmasına karşı düzeltme (checkPlacement).
    private final int[] offX = new int[BLOCKED_TABS.length];
    private final int[] offY = new int[BLOCKED_TABS.length];
    private final long[] placedAt = new long[BLOCKED_TABS.length];
    private final boolean[] driftSeen = new boolean[BLOCKED_TABS.length];
    private final int[] driftDx = new int[BLOCKED_TABS.length];
    private final int[] driftDy = new int[BLOCKED_TABS.length];
    private final boolean[] fixApplied = new boolean[BLOCKED_TABS.length];
    private final boolean[] fixBlocked = new boolean[BLOCKED_TABS.length];
    private boolean placementCheckPending;

    private boolean targetInFront;
    private boolean refreshPending;
    private Rect[] shownRects;
    private Rect[] pendingRects;
    private boolean hasPending;
    private long pendingSince;
    private long lastRedirectAt;
    /** Bekleyen yenilemenin çalışacağı an; daha erken isteyen olay onu öne çekebilir. */
    private long refreshDueAt;
    /** Son sıkı mod taramasından beri pencere / iletişim kutusu değişti mi. */
    private boolean windowStateChanged = true;
    private long lastGuardScanAt;
    /** Sıkı mod taramaları arası en kısa süre; kaldırma menüsü açılır açılmaz yakalansın. */
    private static final long GUARD_MIN_MS = 150;
    /** Pencere kimliği → paket. İlgisiz uygulamaların ağacı her yenilemede istenmesin. */
    private final Map<Integer, String> windowPkg = new HashMap<>();
    /** Son okunan alt menü: sekme dilimleri (soldan sağa) ve güvenli sekme. Hızlı yönlendirme için. */
    private Rect[] lastSlots;
    private int lastBarTop;
    private int lastBarBottom;
    private AccessibilityNodeInfo lastSafeNode;
    private Rect lastSafeRect;
    private long lastFastRedirectAt;
    /** Şu an öndeki uygulama (pencere değişim olaylarından); yalnızca günlük için. */
    private String foregroundPkg;

    // ---- tanılama (olay günlüğü, C2 ekran kaydedici)
    /** C2'nin son TYPE_WINDOW_STATE_CHANGED sınıf adı (etkinlik / iletişim kutusu). */
    private String lastC2Class;
    /** Bu yenilemede C2'nin pencere bilgileri (kaydedici için; targetRoots ile aynı sıra). */
    private final List<AccessibilityWindowInfo> targetInfos = new ArrayList<>();
    private List<AccessibilityNodeInfo> lastTargetRoots = Collections.emptyList();
    private final List<AccessibilityWindowInfo> lastTargetInfos = new ArrayList<>();
    private long lastSlowLogAt;
    private long guardMsThisRefresh;
    private long lastCoverLogAt;
    private long lastAutoDumpAt;
    /** Kaydedicinin "Kaydet / Bitti" düğmesi; servisle yaşar, servis kapanınca kaldırılır. */
    private View recorderButton;
    /** Son yenilemenin başladığı an. */
    private long lastRefreshAt = Long.MIN_VALUE / 2;
    /** Yenileme sayacı (olay günlüğü, 5 sn'lik pencere). */
    private long statSince;
    private int statEvents;
    private int statRefreshes;
    /** Ekran yoğunluğu; her dp() çağrısında kaynaklara gidilmesin. */
    private float density;
    /** Son işlenen pencere paketi; "son görülen uygulamalar" her olayda yazılmasın. */
    private String lastPkgSeen;
    /** Varsayılan klavye (Settings.Secure); en sık 5 sn'de bir okunur. */
    private String cachedIme;
    private long cachedImeAt = Long.MIN_VALUE / 2;

    private final Runnable refreshRunnable = () -> {
        refreshPending = false;
        refresh();
    };
    private final Runnable placementCheck = this::checkPlacement;
    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            refresh();
            if (targetInFront) handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        density = getResources().getDisplayMetrics().density;
        guard = new GuardEngine(this, handler);
        // Güncelleme kurulduysa servis yeniden bağlanır: kurulum için açılan serbest süreyi kapat.
        Vault.endUpdateGraceIfAny(this);
        scheduleRefresh(0);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (guard == null) return;
        CharSequence pkg = event.getPackageName();
        int type = event.getEventType();
        statEvents++;
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != null) {
            rememberPackage(pkg.toString());
            foregroundPkg = pkg.toString();
            noteWindowClass(pkg.toString(), event.getClassName());
        }
        guard.onEvent(event);
        if ((type == AccessibilityEvent.TYPE_VIEW_CLICKED || type == AccessibilityEvent.TYPE_VIEW_SELECTED)
                && isTarget(this, pkg) && isBlockedTabEvent(event)) {
            fastRedirect();
        }
        boolean stateChange = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED;
        if (stateChange) windowStateChanged = true;
        long delay;
        String p = pkg != null ? pkg.toString() : null;
        if (p != null && isTarget(this, p)) {
            delay = 16;
        } else if (p != null && GuardEngine.isGuarded(p) && Vault.isStrictActive(this)) {
            delay = 40; // ana ekran / ayarlar / kaldırma ekranı: silme koruması gecikmesin
        } else if (targetInFront) {
            delay = 16; // C2 öndeyken klavye / gezinme çubuğu olayları da katmanın yerini etkiler
        } else if (stateChange) {
            delay = 60; // uygulama değişti: C2'den çıkıldıysa katmanlar çabuk kalksın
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

    private void shutdown() {
        targetInFront = false;
        refreshPending = false;
        placementCheckPending = false;
        handler.removeCallbacksAndMessages(null);
        removeOverlays();
        hideRecorderButton();
        shownRects = null;
        hasPending = false;
    }

    // ---------------------------------------------------------------- ana döngü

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
        flushRefreshStats(startedAt);
    }

    /**
     * Yenileme sayacı: 5 sn'lik pencerede gelen olay ve yapılan yenileme sayısı. C2 öndeyken
     * ne kadar tarama yapıldığını ölçmek için; yalnızca sayı yüksekse yazılır.
     */
    private void flushRefreshStats(long now) {
        if (statSince == 0) statSince = now;
        if (now - statSince < 5000) return;
        if (statRefreshes >= 10) {
            EventLog.INSTANCE.log(this, EventLog.INFO, foregroundPkg, null, "yenileme sayacı",
                    null, (now - statSince) / 1000 + " sn: " + statEvents + " olay, " + statRefreshes + " yenileme");
        }
        statSince = now;
        statEvents = 0;
        statRefreshes = 0;
    }

    private void refreshInner() {
        boolean strict = Vault.isStrictActive(this);
        long nowMs = SystemClock.uptimeMillis();
        // Sıkı mod ekranın tamamında metin arar: pencere değişince hemen, yoksa en sık 150 ms'de bir.
        boolean guardNow = strict && (windowStateChanged || nowMs - lastGuardScanAt >= GUARD_MIN_MS);
        if (guardNow) {
            windowStateChanged = false;
            lastGuardScanAt = nowMs;
        }
        Rect ime = null;
        int navBarTop = Integer.MAX_VALUE;
        // Hedef uygulamanın tüm pencereleri: arama önerileri gibi açılır pencereler ana pencerenin
        // önüne geçebiliyor, alt menü ise ana pencerede kalıyor. Hepsine bakmak gerekiyor.
        List<AccessibilityNodeInfo> targetRoots = new ArrayList<>();
        List<Rect> targetWins = new ArrayList<>();
        targetInfos.clear();

        List<AccessibilityWindowInfo> windows;
        try {
            windows = getWindows();
        } catch (RuntimeException e) {
            windows = Collections.emptyList();
        }

        // Bölünmüş ekranda hedef uygulama aktif pencere olmayabilir; tüm pencerelere bak.
        for (AccessibilityWindowInfo wi : windows) {
            int type = wi.getType();
            if (type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                Rect r = new Rect();
                wi.getBoundsInScreen(r);
                if (!r.isEmpty()) {
                    if (ime == null) ime = r;
                    else ime.union(r);
                }
                continue;
            }
            if (type != AccessibilityWindowInfo.TYPE_APPLICATION && type != AccessibilityWindowInfo.TYPE_SYSTEM) {
                continue;
            }
            if (type == AccessibilityWindowInfo.TYPE_SYSTEM) {
                Rect r = new Rect();
                wi.getBoundsInScreen(r);
                if (looksLikeNavigationBar(r)) navBarTop = Math.min(navBarTop, r.top);
            }
            String knownPkg = windowPkg.get(wi.getId());
            if (knownPkg != null && !isInteresting(knownPkg, guardNow)) continue;
            AccessibilityNodeInfo root = wi.getRoot();
            if (root == null) continue;
            CharSequence pkg = root.getPackageName();
            if (pkg != null) {
                if (windowPkg.size() > 64) windowPkg.clear();
                windowPkg.put(wi.getId(), pkg.toString());
            }
            if (type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                if (isTarget(this, pkg)) {
                    Rect r = new Rect();
                    wi.getBoundsInScreen(r);
                    targetRoots.add(root);
                    targetWins.add(r);
                    targetInfos.add(wi);
                }
            }
            if (guardNow) guardMsThisRefresh += guard.timedGuard(root, pkg);
        }

        if (windows.isEmpty()) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return; // geçiş anı; mevcut durumu koru, heartbeat tekrar dener
            CharSequence pkg = root.getPackageName();
            if (guardNow) guardMsThisRefresh += guard.timedGuard(root, pkg);
            if (isTarget(this, pkg)) {
                Rect r = new Rect();
                root.getBoundsInScreen(r);
                targetRoots.add(root);
                targetWins.add(r);
                targetInfos.add(null);
            }
        }

        guard.flushLauncherStats(nowMs);

        lastTargetRoots = targetRoots;
        lastTargetInfos.clear();
        lastTargetInfos.addAll(targetInfos);
        if (targetRoots.isEmpty()) {
            leaveTarget();
            return;
        }
        if (C2Recorder.INSTANCE.getArmed() && wm != null && recorderButton == null) {
            recorderButton = C2Recorder.INSTANCE.showButton(this, wm, () -> {
                recordC2("elle");
                return kotlin.Unit.INSTANCE;
            }, () -> {
                hideRecorderButton();
                return kotlin.Unit.INSTANCE;
            });
        }
        if (!targetInFront) {
            targetInFront = true;
            handler.removeCallbacks(heartbeat);
            handler.postDelayed(heartbeat, 250);
        }

        List<AccessibilityNodeInfo> tabs = null;
        Rect targetWin = targetWins.get(0);
        for (int i = 0; i < targetRoots.size() && tabs == null; i++) {
            tabs = findBottomTabs(targetRoots.get(i), targetWins.get(i), ime);
            if (tabs != null) targetWin = targetWins.get(i);
        }
        if (tabs != null) rememberTabs(tabs, targetWin);

        // Katmanlar bu çizginin altına inmez: altında klavye ya da sistemin geri/ana ekran tuşları var.
        int floor = Math.min(targetWin.bottom, navBarTop);
        if (ime != null && ime.top > targetWin.top && ime.top < floor
                && ime.left < targetWin.right && ime.right > targetWin.left) {
            floor = ime.top;
        }

        boolean detectionWorks = Prefs.of(this).getBoolean(C2Targets.KEY_TABS_DETECTED, false);
        Rect[] candidate = null;
        if (tabs != null) {
            if (!detectionWorks) Prefs.of(this).edit().putBoolean(C2Targets.KEY_TABS_DETECTED, true).apply();
            detectionWorks = true;
            candidate = coverRects(tabs, targetWin, floor);
        } else if (!detectionWorks && ime == null) {
            // Sekmeler ağaçtan hiç okunamıyorsa ekran geometrisine göre tahmin et.
            // Klavye açıkken yapma, yoksa klavye tuşlarını kapatırız.
            candidate = new Rect[BLOCKED_TABS.length];
            for (int i = 0; i < BLOCKED_TABS.length; i++) candidate[i] = fallbackTabRect(targetWin, floor, BLOCKED_TABS[i]);
        }
        applyStable(candidate);
        redirectIfOnBlockedTab(targetRoots, tabs, targetWin, floor, ime != null, detectionWorks);
        if (!placementCheckPending) {
            placementCheckPending = true;
            handler.postDelayed(placementCheck, PLACEMENT_CHECK_MS);
        }
    }

    /** Bu pencerenin ağacını okumak gerekiyor mu: C2 ya da sıkı modun koruduğu ekran. */
    private boolean isInteresting(String pkg, boolean guardNow) {
        if (isTarget(this, pkg)) return true;
        return guardNow && GuardEngine.isGuarded(pkg);
    }

    /** Pencere değişimi: sınıf adını sakla ve ilgili paketlerde günlüğe yaz. */
    private void noteWindowClass(String pkg, CharSequence cls) {
        guard.noteClass(pkg, cls);
        boolean target = isTarget(this, pkg);
        if (target) lastC2Class = cls != null ? cls.toString() : "";
        if (target || GuardEngine.isGuarded(pkg) || GuardEngine.isInstaller(pkg)) {
            EventLog.INSTANCE.window(this, pkg, cls);
        }
    }

    /**
     * "Son görülen uygulamalar" listesi (hedef eklemek için). Ana ekran, klavye, ayarlar,
     * kurulum aracı ve sistem arayüzü kaydedilmez: C2'den VOC2'ye dönerken son görülen ana ekran
     * olur, hedefe eklenirse kilit ana ekranın alt satırını kaplayabilirdi.
     */
    private void rememberPackage(String pkg) {
        if (pkg.equals(lastPkgSeen)) return; // yalnızca değişince
        lastPkgSeen = pkg;
        if (!C2Targets.isCandidate(pkg, getPackageName(), defaultImePackage())) return;
        C2Targets.remember(this, pkg);
    }

    /** Varsayılan klavyenin paketi; 5 sn önbellek. */
    private String defaultImePackage() {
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
        String ime = cachedIme;
        if (ime == null) return null;
        int slash = ime.indexOf('/');
        return slash > 0 ? ime.substring(0, slash) : ime;
    }

    // ---------------------------------------------------------------- C2 katmanı

    private void leaveTarget() {
        if (targetInFront) hideRecorderButton();

        targetInFront = false;
        lastSlots = null;
        lastSafeNode = null;
        lastSafeRect = null;
        handler.removeCallbacks(heartbeat);
        handler.removeCallbacks(placementCheck);
        placementCheckPending = false;
        hideOverlays();
        shownRects = null;
        hasPending = false;
    }

    /**
     * Geri tuşu, klavye, gezinme çubuğu ya da ekran animasyonları sırasında sekmelerin konumu
     * bir an için farklı okunabiliyor, ağaç yarım güncellendiğinde hiç okunamayabiliyor.
     * - Hiçbir katman yokken sekmeler bulununca beklemeden kapatılır.
     * - Taşıma, yeni konum MOVE_SETTLE_MS boyunca değişmeden okununca yapılır; o sırada eski
     *   yerinde kalır, araya boş an girmez.
     * - Sekmeler kaybolunca katman hemen kalkmaz, HIDE_SETTLE_MS boyunca hiç görünmezlerse kalkar;
     *   anlık okuma boşlukları yanıp sönmeye ve dokunulabilir aralığa yol açmasın.
     */
    private void applyStable(Rect[] candidate) {
        if (allNull(candidate)) candidate = null;
        long now = SystemClock.uptimeMillis();
        if (similar(candidate, shownRects)) {
            hasPending = false;
            return;
        }
        if (allNull(shownRects) && candidate != null) {
            logCover("katman açıldı", candidate);
            show(candidate);
            hasPending = false;
            scheduleRefresh(MOVE_SETTLE_MS); // ilk konum animasyon ortasında okunmuş olabilir; doğrula
            return;
        }
        if (candidate != null) {
            Rect[] bridge = bridge(shownRects, candidate);
            if (bridge == null) {
                // Büyük sıçrama (klavye açıldı, menü yukarı çıktı): eski yerde beklemek sekmeyi
                // açıkta bırakır. Hemen taşı, sonraki okumalar konumu düzeltir.
                logCover("sıçrama", candidate);
                show(candidate);
                hasPending = false;
                scheduleRefresh(MOVE_SETTLE_MS);
                return;
            }
            // Küçük kayma: oturana kadar eski ve yeni yerin birleşimini kapla; aradaki geçişte
            // dokunulabilir boşluk kalmasın. shownRects değişmez, oturunca tam yere geçilir.
            placeOverlays(bridge);
        }
        if (!hasPending || !similar(candidate, pendingRects)) {
            pendingRects = candidate;
            pendingSince = now;
            hasPending = true;
        }
        long wait = (candidate == null ? HIDE_SETTLE_MS : MOVE_SETTLE_MS) - (now - pendingSince);
        if (wait <= 0) {
            logCover(candidate == null ? "katman kalktı" : "taşındı", candidate);
            show(candidate);
            hasPending = false;
            scheduleRefresh(MOVE_SETTLE_MS);
        } else {
            scheduleRefresh(wait);
        }
    }

    /**
     * Eski ve yeni konumun sekme sekme birleşimi. Birleşim sekmenin iki katından uzunsa ya da
     * yana kayıyorsa (başka içeriği kapatır) null döner; o zaman doğrudan yeni yere geçilir.
     */
    private Rect[] bridge(Rect[] from, Rect[] to) {
        if (from == null || to == null || from.length != to.length) return null;
        Rect[] out = new Rect[to.length];
        for (int i = 0; i < to.length; i++) {
            Rect a = from[i];
            Rect b = to[i];
            if (a == null || b == null) {
                out[i] = b != null ? new Rect(b) : (a != null ? new Rect(a) : null);
                continue;
            }
            Rect u = new Rect(a);
            u.union(b);
            int h = Math.max(a.height(), b.height());
            if (u.height() > h * 2 || u.width() > Math.max(a.width(), b.width()) + dp(16)) return null;
            out[i] = u;
        }
        return out;
    }

    private static boolean allNull(Rect[] rects) {
        if (rects == null) return true;
        for (Rect r : rects) if (r != null) return false;
        return true;
    }

    private void show(Rect[] rects) {
        if (rects == null) {
            hideOverlays();
        } else {
            placeOverlays(rects);
        }
        shownRects = rects;
    }

    private boolean similar(Rect[] a, Rect[] b) {
        if (a == null || b == null) return a == b;
        if (a.length != b.length) return false;
        int tol = dp(4);
        for (int i = 0; i < a.length; i++) {
            if (a[i] == null || b[i] == null) {
                if (a[i] != b[i]) return false;
                continue;
            }
            if (Math.abs(a[i].left - b[i].left) > tol || Math.abs(a[i].top - b[i].top) > tol
                    || Math.abs(a[i].right - b[i].right) > tol || Math.abs(a[i].bottom - b[i].bottom) > tol) {
                return false;
            }
        }
        return true;
    }

    /**
     * Alt menüdeki 5 sekmeyi soldan sağa döndürür. Klavye açıkken menü klavyenin üstüne
     * çıkabildiği için "alt kısım", pencerenin klavyeden yukarıda kalan bölümüne göre hesaplanır.
     */
    private List<AccessibilityNodeInfo> findBottomTabs(AccessibilityNodeInfo root, Rect win, Rect ime) {
        int w = win.width();
        int areaBottom = win.bottom;
        if (ime != null && ime.top > win.top && ime.top < win.bottom
                && ime.left < win.right && ime.right > win.left) {
            areaBottom = ime.top;
        }
        int h = areaBottom - win.top;
        if (w <= 0 || h <= 0) return null;

        List<AccessibilityNodeInfo> candidates = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        Rect b = new Rect();
        int visited = 0;
        while (!stack.isEmpty() && visited++ < 4000) {
            AccessibilityNodeInfo n = stack.pop();
            n.getBoundsInScreen(b);
            if (b.bottom < win.top + h * 0.6f) continue; // altı ekranın üst kısmında kalan dalı atla
            if (n.isVisibleToUser()
                    && b.top >= win.top + h * 0.75f
                    && b.height() >= dp(32) && b.height() <= dp(120)
                    && b.width() >= w / 8 && b.width() <= w / 3) {
                candidates.add(n);
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) stack.push(c);
            }
        }

        List<AccessibilityNodeInfo> best = null;
        int bestY = Integer.MIN_VALUE;
        for (AccessibilityNodeInfo anchor : candidates) {
            int cy = bounds(anchor).centerY();
            if (cy <= bestY) continue;
            List<AccessibilityNodeInfo> row = new ArrayList<>();
            for (AccessibilityNodeInfo c : candidates) {
                if (Math.abs(bounds(c).centerY() - cy) <= dp(12)) row.add(c);
            }
            List<AccessibilityNodeInfo> cols = toColumns(row);
            if (cols.size() == TAB_COUNT
                    && bounds(cols.get(0)).left <= win.left + w / 10
                    && bounds(cols.get(TAB_COUNT - 1)).right >= win.right - w / 10) {
                best = cols;
                bestY = cy;
            }
        }
        return best;
    }

    /** Aynı sütundaki iç içe düğümleri tekilleştirir (en genişi kalır), soldan sağa sıralar. */
    private List<AccessibilityNodeInfo> toColumns(List<AccessibilityNodeInfo> row) {
        List<AccessibilityNodeInfo> sorted = new ArrayList<>(row);
        Collections.sort(sorted, (a, c) -> {
            int byWidth = bounds(c).width() - bounds(a).width();
            if (byWidth != 0) return byWidth;
            return Boolean.compare(c.isClickable(), a.isClickable());
        });
        List<AccessibilityNodeInfo> cols = new ArrayList<>();
        for (AccessibilityNodeInfo n : sorted) {
            Rect r = bounds(n);
            boolean overlaps = false;
            for (AccessibilityNodeInfo k : cols) {
                Rect o = bounds(k);
                int overlap = Math.min(r.right, o.right) - Math.max(r.left, o.left);
                if (overlap > Math.min(r.width(), o.width()) / 2) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) cols.add(n);
        }
        Collections.sort(cols, (a, c) -> bounds(a).left - bounds(c).left);
        return cols;
    }

    /**
     * Engelli sekmelerin kaplanacağı alanlar: sekmenin tüm dilimi (komşu sekmeyle arasındaki
     * boşluğun ortasına kadar) ve menü çubuğunun tüm yüksekliği. Yalnızca sekme düğümünü
     * kaplamak kenarlarda dokunulabilir şeritler bırakıyordu. floor'un altına inilmez;
     * tamamen altında kalan sekmenin (ör. klavyenin arkasında) katmanı null olur.
     */
    private Rect[] coverRects(List<AccessibilityNodeInfo> tabs, Rect win, int floor) {
        Rect[] cols = new Rect[TAB_COUNT];
        int top = Integer.MAX_VALUE;
        int bottom = Integer.MIN_VALUE;
        for (int i = 0; i < TAB_COUNT; i++) {
            cols[i] = bounds(tabs.get(i));
            top = Math.min(top, cols[i].top);
            bottom = Math.max(bottom, cols[i].bottom);
        }
        Rect bar = barBounds(tabs.get(0), cols, top, bottom);
        if (bar != null) {
            top = Math.max(Math.min(top, bar.top), top - dp(24));
            bottom = Math.min(Math.max(bottom, bar.bottom), bottom + dp(12));
        }
        top -= dp(2);
        bottom = Math.min(bottom + dp(2), floor);

        Rect[] out = new Rect[BLOCKED_TABS.length];
        for (int k = 0; k < BLOCKED_TABS.length; k++) {
            int i = BLOCKED_TABS[k];
            int left = i == 0 ? Math.min(win.left, cols[0].left) : (cols[i - 1].right + cols[i].left) / 2;
            int right = i == TAB_COUNT - 1 ? Math.max(win.right, cols[i].right) : (cols[i].right + cols[i + 1].left) / 2;
            if (bottom - top >= dp(16) && right > left) out[k] = new Rect(left, top, right, bottom);
        }
        return out;
    }

    /** Sekmeleri içeren menü çubuğu (ortak üst düğüm); sekmelerden çok daha yüksekse yok sayılır. */
    private Rect barBounds(AccessibilityNodeInfo first, Rect[] cols, int top, int bottom) {
        AccessibilityNodeInfo n = first.getParent();
        for (int depth = 0; depth < 4 && n != null; depth++, n = n.getParent()) {
            Rect r = bounds(n);
            if (r.left <= cols[0].left && r.right >= cols[TAB_COUNT - 1].right) {
                return r.height() <= (bottom - top) + dp(48) ? r : null;
            }
        }
        return null;
    }

    /** Sistemin alttaki gezinme çubuğu: geri / ana ekran tuşları ya da hareket çizgisi. */
    private boolean looksLikeNavigationBar(Rect r) {
        if (wm == null || r.isEmpty()) return false;
        Point size = new Point();
        wm.getDefaultDisplay().getRealSize(size);
        return r.height() <= dp(96) && r.bottom >= size.y - dp(2) && r.top > size.y / 2
                && r.width() >= size.x / 2;
    }

    private Rect fallbackTabRect(Rect win, int floor, int index) {
        int tabWidth = win.width() / TAB_COUNT;
        int left = win.left + index * tabWidth;
        return new Rect(left, floor - dp(64), left + tabWidth, floor);
    }

    private void redirectIfOnBlockedTab(List<AccessibilityNodeInfo> roots, List<AccessibilityNodeInfo> tabs,
                                        Rect win, int floor, boolean imeVisible, boolean detectionWorks) {
        boolean onBlocked = false;
        String why = null;
        if (tabs != null) {
            for (int idx : BLOCKED_TABS) {
                if (hasSelected(tabs.get(idx), 3)) {
                    onBlocked = true;
                    why = "seçili sekme " + idx;
                }
            }
        }
        for (int i = 0; i < roots.size() && !onBlocked; i++) {
            if (looksLikeShuffle(roots.get(i))) {
                onBlocked = true;
                why = "Shuffle metni";
            }
        }
        if (!onBlocked) return;

        long now = SystemClock.uptimeMillis();
        if (now - lastRedirectAt < 1200) return;
        lastRedirectAt = now;
        if (C2Recorder.INSTANCE.getArmed() && now - lastAutoDumpAt > 5000) {
            // Engelli sekme: kilit açılmadan, yönlendirmeden hemen önceki ağacı kaydet.
            lastAutoDumpAt = now;
            recordC2("otomatik: yönlendirme öncesi (" + why + ")");
        }
        EventLog.INSTANCE.log(this, EventLog.REDIRECT, roots.isEmpty() ? null : roots.get(0).getPackageName(),
                lastC2Class, why, null, tabs != null ? "Sohbet sekmesine tıkla" : "tahmini konuma dokun");

        if (tabs != null) {
            AccessibilityNodeInfo safe = tabs.get(SAFE_TAB);
            if (!clickNodeOrAncestor(safe)) tap(bounds(safe));
        } else if (!detectionWorks && !imeVisible) {
            tap(fallbackTabRect(win, floor, SAFE_TAB));
        }
    }

    /** Alt menünün son konumunu sakla: tıklama olayı geldiğinde ağacı yeniden taramadan karar verilir. */
    private void rememberTabs(List<AccessibilityNodeInfo> tabs, Rect win) {
        Rect[] cols = new Rect[TAB_COUNT];
        int top = Integer.MAX_VALUE;
        int bottom = Integer.MIN_VALUE;
        for (int i = 0; i < TAB_COUNT; i++) {
            cols[i] = bounds(tabs.get(i));
            top = Math.min(top, cols[i].top);
            bottom = Math.max(bottom, cols[i].bottom);
        }
        Rect[] slots = new Rect[TAB_COUNT];
        for (int i = 0; i < TAB_COUNT; i++) {
            int left = i == 0 ? Math.min(win.left, cols[0].left) : (cols[i - 1].right + cols[i].left) / 2;
            int right = i == TAB_COUNT - 1 ? Math.max(win.right, cols[i].right) : (cols[i].right + cols[i + 1].left) / 2;
            slots[i] = new Rect(left, top, right, bottom);
        }
        lastSlots = slots;
        lastBarTop = top - dp(24);
        lastBarBottom = bottom + dp(12);
        lastSafeNode = tabs.get(SAFE_TAB);
        lastSafeRect = cols[SAFE_TAB];
    }

    /**
     * Tıklanan / seçilen görünüm engelli bir sekmenin diliminde mi? Katmanın arasından bir dokunuş
     * sızarsa (katman yer değiştirirken) olay sekme açılmadan önce gelir.
     */
    private boolean isBlockedTabEvent(AccessibilityEvent event) {
        Rect[] slots = lastSlots;
        if (slots == null) return false;
        AccessibilityNodeInfo src = event.getSource();
        if (src == null) return false;
        Rect b = bounds(src);
        if (b.isEmpty() || b.height() > dp(140)) return false;
        int cx = b.centerX();
        int cy = b.centerY();
        if (cy < lastBarTop || cy > lastBarBottom) return false;
        for (int idx : BLOCKED_TABS) {
            if (cx >= slots[idx].left && cx < slots[idx].right) return true;
        }
        return false;
    }

    /** Engelli sekmeye dokunulduğu anda, ekran taraması beklenmeden 2. sekmeye geç. */
    private void fastRedirect() {
        long now = SystemClock.uptimeMillis();
        if (now - lastFastRedirectAt < 300) return;
        lastFastRedirectAt = now;
        EventLog.INSTANCE.log(this, EventLog.REDIRECT, null, lastC2Class, "engelli sekmeye dokunuş",
                null, "hızlı yönlendirme");
        AccessibilityNodeInfo safe = lastSafeNode;
        boolean done = false;
        if (safe != null && safe.refresh()) done = clickNodeOrAncestor(safe);
        if (!done && lastSafeRect != null) tap(lastSafeRect);
        scheduleRefresh(0);
    }

    private boolean looksLikeShuffle(AccessibilityNodeInfo root) {
        return hasText(root, "Shuffle") && hasText(root, "Filtrele");
    }

    private boolean hasSelected(AccessibilityNodeInfo n, int depth) {
        if (n == null) return false;
        if (n.isSelected()) return true;
        if (depth <= 0) return false;
        for (int i = 0; i < n.getChildCount(); i++) {
            if (hasSelected(n.getChild(i), depth - 1)) return true;
        }
        return false;
    }

    private boolean clickNodeOrAncestor(AccessibilityNodeInfo n) {
        for (int i = 0; i < 4 && n != null; i++, n = n.getParent()) {
            if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    private void tap(Rect r) {
        Path p = new Path();
        p.moveTo(r.centerX(), r.centerY());
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 50))
                .build();
        dispatchGesture(g, null, null);
    }

    /** C2 katmanının açılıp kapanması ve sıçramaları (taşımalar en sık 300 ms'de bir). */
    private void logCover(String what, Rect[] rects) {
        long now = SystemClock.uptimeMillis();
        boolean edge = what.startsWith("katman");
        if (!edge && now - lastCoverLogAt < 300) return;
        lastCoverLogAt = now;
        StringBuilder sb = new StringBuilder();
        if (rects != null) {
            for (Rect r : rects) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(r == null ? "-" : r.toShortString());
            }
        }
        EventLog.INSTANCE.log(this, EventLog.C2_COVER, null, lastC2Class, what, null, sb.toString());
    }

    private void hideRecorderButton() {
        C2Recorder.INSTANCE.hideButton(wm, recorderButton);
        recorderButton = null;
    }

    /** C2'nin şu anki pencerelerini kaydediciye ver. */
    private void recordC2(String label) {
        List<AccessibilityNodeInfo> roots = lastTargetRoots;
        if (roots.isEmpty()) {
            Toast.makeText(this, "C2 penceresi okunamadı, bir saniye sonra tekrar dene", Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence pkg = roots.get(0).getPackageName();
        List<AccessibilityWindowInfo> infos = new ArrayList<>(lastTargetInfos);
        while (infos.size() < roots.size()) infos.add(null);
        C2Recorder.INSTANCE.dump(this, pkg != null ? pkg.toString() : "?", infos, roots, label, lastC2Class);
    }

    /**
     * Katman pencereleri bir kez eklenir ve sonra yalnızca yeri değiştirilir / gizlenir.
     * Her seferinde pencere ekleyip kaldırmak gecikmeye ve görünür kaymaya yol açıyordu.
     */
    private void placeOverlays(Rect[] rects) {
        if (wm == null) return;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < rects.length; i++) {
            Rect r = rects[i];
            if (r == null || r.isEmpty()) {
                hideOverlay(i);
                continue;
            }
            try {
                if (overlays[i] == null) {
                    View v = createBlockView();
                    wm.addView(v, layoutParams(i, r, true));
                    overlays[i] = v;
                    resetDrift(i, now);
                } else if (!overlayVisible[i] || !r.equals(overlayRects[i])) {
                    overlays[i].setVisibility(View.VISIBLE);
                    wm.updateViewLayout(overlays[i], layoutParams(i, r, true));
                    resetDrift(i, now);
                }
                overlayRects[i] = new Rect(r);
                overlayVisible[i] = true;
            } catch (RuntimeException e) {
                overlays[i] = null;
                overlayRects[i] = null;
                overlayVisible[i] = false;
            }
        }
    }

    private void hideOverlays() {
        for (int i = 0; i < overlays.length; i++) hideOverlay(i);
    }

    private void hideOverlay(int i) {
        if (overlays[i] == null || !overlayVisible[i]) return;
        overlayVisible[i] = false;
        try {
            overlays[i].setVisibility(View.GONE);
            wm.updateViewLayout(overlays[i], layoutParams(i, overlayRects[i], false));
        } catch (RuntimeException e) {
            overlays[i] = null;
            overlayRects[i] = null;
        }
    }

    private void resetDrift(int i, long now) {
        placedAt[i] = now;
        driftSeen[i] = false;
        fixApplied[i] = false;
        fixBlocked[i] = false;
    }

    /**
     * Bazı Android sürümleri / ROM'lar katman penceresini istenen yerden kaydırıyor (sistem
     * çubukları, klavye). Pencerenin ekrandaki gerçek yerini okuyup farkı telafi ederiz.
     * Aynı fark iki ardışık kontrolde görülmeden düzeltmeyiz; düzeltme pencereyi hiç
     * oynatmadıysa (sistem sınırlıyorsa) geri alır, o konum için bir daha denemeyiz.
     */
    private void checkPlacement() {
        placementCheckPending = false;
        if (wm == null) return;
        long now = SystemClock.uptimeMillis();
        int[] loc = new int[2];
        for (int i = 0; i < overlays.length; i++) {
            View v = overlays[i];
            Rect want = overlayRects[i];
            if (v == null || want == null || !overlayVisible[i] || !v.isAttachedToWindow()) continue;
            if (now - placedAt[i] < SETTLE_BEFORE_CHECK_MS) continue; // yeni konumuna henüz geçmemiş olabilir
            v.getLocationOnScreen(loc);
            int dx = want.left - loc[0];
            int dy = want.top - loc[1];
            boolean off = Math.abs(dx) > 1 || Math.abs(dy) > 1;
            if (fixApplied[i]) {
                fixApplied[i] = false;
                if (off && dx == driftDx[i] && dy == driftDy[i]) {
                    offX[i] -= dx;
                    offY[i] -= dy;
                    fixBlocked[i] = true;
                    EventLog.INSTANCE.log(this, EventLog.C2_COVER, null, lastC2Class, "düzeltme geri alındı " + i,
                            null, "off=" + offX[i] + "," + offY[i]);
                    relayout(i, now);
                    continue;
                }
            }
            if (!off || fixBlocked[i]) {
                driftSeen[i] = false;
                continue;
            }
            if (!driftSeen[i] || dx != driftDx[i] || dy != driftDy[i]) {
                driftSeen[i] = true;
                driftDx[i] = dx;
                driftDy[i] = dy;
                continue;
            }
            driftSeen[i] = false;
            int nx = offX[i] + dx;
            int ny = offY[i] + dy;
            if (Math.abs(nx) > dp(64) || Math.abs(ny) > dp(64)) continue;
            offX[i] = nx;
            offY[i] = ny;
            fixApplied[i] = true;
            EventLog.INSTANCE.log(this, EventLog.C2_COVER, null, lastC2Class, "kayma düzeltmesi " + i,
                    null, "dx=" + dx + " dy=" + dy + " → off=" + nx + "," + ny);
            relayout(i, now);
        }
    }

    private void relayout(int i, long now) {
        try {
            wm.updateViewLayout(overlays[i], layoutParams(i, overlayRects[i], true));
            placedAt[i] = now;
        } catch (RuntimeException e) {
            overlays[i] = null;
            overlayRects[i] = null;
            overlayVisible[i] = false;
        }
    }

    private void removeOverlays() {
        for (int i = 0; i < overlays.length; i++) {
            if (overlays[i] != null && wm != null) {
                try {
                    wm.removeView(overlays[i]);
                } catch (RuntimeException ignored) {
                }
            }
            overlays[i] = null;
            overlayRects[i] = null;
            overlayVisible[i] = false;
        }
    }

    private View createBlockView() {
        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF20B1020);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0x40FFFFFF);
        box.setBackground(bg);

        ImageView icon = new ImageView(this);
        icon.setImageResource(com.volkan.core.R.drawable.ic_block);
        int size = dp(24);
        box.addView(icon, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        // Tıklanabilir görünüm dokunuşu kendisi tüketir: alttaki sekmeye geçmez. Dokunma
        // dinleyicisine gerek yok (lint: ClickableViewAccessibility).
        box.setClickable(true);
        box.setContentDescription(getString(R.string.tab_block_description));
        return box;
    }

    private WindowManager.LayoutParams layoutParams(int i, Rect r, boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                r.width(), r.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = r.left + offX[i];
        lp.y = r.top + offY[i];
        lp.windowAnimations = 0;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        if (Build.VERSION.SDK_INT >= 30) {
            // Android 11+ pencereyi varsayılan olarak durum / gezinme çubuğu ve klavyeye göre
            // yerleştiriyor; çubuk ya da klavye açılıp kapandıkça katman kayıyordu.
            // x / y'yi doğrudan ekran koordinatı olarak kullan.
            lp.setFitInsetsTypes(0);
            lp.setFitInsetsSides(0);
            lp.setFitInsetsIgnoringVisibility(true);
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }

    // ---------------------------------------------------------------- yardımcılar

    /** Ayrıştırılmış hedef listesi; tercih metni değişmedikçe yeniden bölünmez. */
    private static final class Targets {
        final String raw;
        final Set<String> set;

        Targets(String raw, Set<String> set) {
            this.raw = raw;
            this.set = set;
        }
    }

    private static volatile Targets targetsCache;

    /** Sıcak yolda (her olay, her pencere) çağrılır: metin değişmediyse önbellekten döner. */
    static Set<String> getTargets(Context ctx) {
        String raw = Prefs.of(ctx).getString(C2Targets.KEY_TARGETS, C2Targets.DEFAULT_TARGETS);
        if (raw == null) raw = "";
        Targets t = targetsCache;
        if (t != null && t.raw.equals(raw)) return t.set;
        Set<String> out = new HashSet<>();
        for (String s : raw.split(",")) {
            s = s.trim();
            if (!s.isEmpty()) out.add(s);
        }
        Set<String> frozen = Collections.unmodifiableSet(out);
        targetsCache = new Targets(raw, frozen);
        return frozen;
    }

    static boolean isTarget(Context ctx, CharSequence pkg) {
        if (pkg == null) return false;
        String p = pkg.toString();
        return p.contains("connected2") || getTargets(ctx).contains(p);
    }

    private static boolean hasText(AccessibilityNodeInfo root, String text) {
        List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByText(text);
        return found != null && !found.isEmpty();
    }

    private static Rect bounds(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return r;
    }

    private int dp(int v) {
        if (density == 0f) density = getResources().getDisplayMetrics().density;
        return Math.round(v * density);
    }
}
