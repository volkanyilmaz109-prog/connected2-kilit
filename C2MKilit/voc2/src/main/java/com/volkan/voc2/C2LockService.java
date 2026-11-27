package com.volkan.voc2;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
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
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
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
 * 1. connected2.me ekrandayken o anki ekranı izinli ekran kurallarına (C2Rules,
 *    assets/c2_rules.json) göre sınıflar. İzinli olmayan ekran görünür olduğu sürece C2
 *    penceresinin tamamı opak bir örtüyle kaplanır ve Sohbet sekmesine dönülür. Kapalı bir
 *    sekmeye dokunulduğu an örtü önleyici olarak açılır (içerik bir kare bile görünmesin).
 *    Örtü konum kovalamaz: klavye ya da gezinme çubuğuyla titremez (Faz 4).
 * 2. Sıkı mod açıkken VOC2'nin uygulama bilgisi / erişilebilirlik sayfası veya kaldırma ekranı
 *    açılırsa ana ekrana döndürür (GuardEngine, :core).
 *
 * Site engeli ayrı uygulamada: VOCD.
 */
public class C2LockService extends AccessibilityService {

    // Alt menü sırası: 0 = Keşfet, 1 = Sohbet, 2 = Shuffle, 3 = Promote, 4 = Profil
    private static final int TAB_COUNT = 5;
    private static final int SAFE_TAB = 1;
    /** Önleyici örtü en az bu kadar açık kalır: sekme değişmeden yapılan tarama onu kaldırmasın. */
    private static final long PREEMPT_HOLD_MS = 600;
    private static final long HEARTBEAT_MS = 500;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    /** Sıkı mod koruması (ortak, :core). */
    private GuardEngine guard;

    /** Kapalı sekmeler (kurallardan ve kullanıcının değişikliklerinden). */
    private int[] blockedTabs = {0, 2, 3};

    private boolean targetInFront;
    private boolean refreshPending;
    /** Bekleyen yenilemenin çalışacağı an; daha erken isteyen olay onu öne çekebilir. */
    private long refreshDueAt;
    private long lastRedirectAt;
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

    /** C2 penceresini kaplayan örtü (bir kez eklenir, sonra gösterilir / gizlenir). */
    private View cover;
    private TextView coverLabel;
    private boolean coverShown;
    private long preemptedAt = Long.MIN_VALUE / 2;
    private Rect lastTargetWin;
    private List<AccessibilityNodeInfo> lastTabs;
    private String lastDecisionKey;

    // ---- tanılama (olay günlüğü, C2 ekran kaydedici)
    /** C2'nin son TYPE_WINDOW_STATE_CHANGED sınıf adı (etkinlik / iletişim kutusu). */
    private String lastC2Class;
    /** Bu yenilemede C2'nin pencere bilgileri (kaydedici için; targetRoots ile aynı sıra). */
    private final List<AccessibilityWindowInfo> targetInfos = new ArrayList<>();
    private List<AccessibilityNodeInfo> lastTargetRoots = Collections.emptyList();
    private final List<AccessibilityWindowInfo> lastTargetInfos = new ArrayList<>();
    private long lastSlowLogAt;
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
    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            refresh();
            if (targetInFront) handler.postDelayed(this, HEARTBEAT_MS);
        }
    };

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        density = getResources().getDisplayMetrics().density;
        guard = new GuardEngine(this, handler);
        guard.attach(wm);
        // Yeni sürüm açıldıysa güncelleme için bekletilen kurulum aracı kuralı biter.
        GuardEngine.endInstallerPause();
        Vault.endUpdateGraceIfAny(this);
        attachCover();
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
        long delay;
        String p = pkg != null ? pkg.toString() : null;
        if (p != null && isTarget(this, p)) {
            // Ekran değişimi hemen; diğer içerik olayları (kaydırma, yazma) en sık 100 ms'de bir.
            delay = stateChange ? 16 : Math.max(16, lastRefreshAt + 100 - SystemClock.uptimeMillis());
        } else if (stateChange) {
            delay = 60; // uygulama değişti: C2'den çıkıldıysa örtü çabuk kalksın
        } else {
            // İlgisiz bir uygulamanın içerik olayı (video arayüzü, animasyon): boşa pil harcamasın.
            return;
        }
        requestRefresh(delay);
    }


    private void shutdown() {
        targetInFront = false;
        refreshPending = false;
        handler.removeCallbacksAndMessages(null);
        if (guard != null) guard.detach();
        removeCover();
        hideRecorderButton();
    }

    // ---------------------------------------------------------------- ana döngü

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
        refreshInner();
        long took = SystemClock.uptimeMillis() - startedAt;
        if (took >= 120 && startedAt - lastSlowLogAt > 3000) {
            lastSlowLogAt = startedAt;
            EventLog.INSTANCE.log(this, EventLog.SLOW, foregroundPkg, null,
                    "yenileme " + took + " ms", null, "");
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
        Rect ime = null;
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
            if (type != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            String knownPkg = windowPkg.get(wi.getId());
            if (knownPkg != null && !isTarget(this, knownPkg)) continue;
            AccessibilityNodeInfo root = wi.getRoot();
            if (root == null) continue;
            CharSequence pkg = root.getPackageName();
            if (pkg != null) {
                if (windowPkg.size() > 64) windowPkg.clear();
                windowPkg.put(wi.getId(), pkg.toString());
            }
            if (isTarget(this, pkg)) {
                Rect r = new Rect();
                wi.getBoundsInScreen(r);
                targetRoots.add(root);
                targetWins.add(r);
                targetInfos.add(wi);
            }
        }
        if (windows.isEmpty()) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return; // geçiş anı; mevcut durumu koru, heartbeat tekrar dener
            if (isTarget(this, root.getPackageName())) {
                Rect r = new Rect();
                root.getBoundsInScreen(r);
                targetRoots.add(root);
                targetWins.add(r);
                targetInfos.add(null);
            }
        }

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
            handler.postDelayed(heartbeat, HEARTBEAT_MS);
        }

        // Ana pencere (en büyük) örtünün yeri; alt menü hangi penceredeyse sekmeler oradan.
        Rect targetWin = targetWins.get(0);
        for (Rect r : targetWins) {
            if ((long) r.width() * r.height() > (long) targetWin.width() * targetWin.height()) targetWin = r;
        }
        List<AccessibilityNodeInfo> tabs = null;
        for (int i = 0; i < targetRoots.size() && tabs == null; i++) {
            tabs = findBottomTabs(targetRoots.get(i), targetWins.get(i), ime);
        }
        if (tabs != null) rememberTabs(tabs, targetWin);
        lastTargetWin = targetWin;
        lastTabs = tabs;

        C2Rules.RuleSet rules = C2Rules.INSTANCE.load(this);
        java.util.Set<String> allowed = C2Rules.INSTANCE.userAllowed(this);
        java.util.Set<String> blocked = C2Rules.INSTANCE.userBlocked(this);
        updateBlockedTabs(rules, allowed, blocked);
        C2Rules.Decision d = C2Rules.INSTANCE.decide(rules, new NodeProbe(targetRoots, tabs), allowed, blocked);
        logDecision(d);

        if (!d.getAllow()) {
            C2Rules.Rule rule = d.getRule();
            showCover(targetWin, rule != null ? rule.getLabel() : getString(R.string.cover_unknown));
            redirect(rule, tabs, why(d));
        } else if (SystemClock.uptimeMillis() - preemptedAt > PREEMPT_HOLD_MS) {
            hideCover();
        }
    }

    private static String why(C2Rules.Decision d) {
        return d.getReason();
    }

    private void updateBlockedTabs(C2Rules.RuleSet rules, java.util.Set<String> allowed, java.util.Set<String> blocked) {
        java.util.Set<Integer> set = rules.blockedTabs(allowed, blocked);
        int[] out = new int[set.size()];
        int i = 0;
        for (Integer t : set) out[i++] = t;
        blockedTabs = out;
    }

    /** Karar değişince günlüğe yaz: tanınmayan ekranlar kural dosyasını büyütmek için gerekli. */
    private void logDecision(C2Rules.Decision d) {
        String key = (d.getRule() != null ? d.getRule().getName() : "?") + (d.getAllow() ? "+" : "-");
        if (key.equals(lastDecisionKey)) return;
        lastDecisionKey = key;
        EventLog.INSTANCE.log(this, EventLog.C2_COVER, null, lastC2Class, d.getReason(), null,
                d.getAllow() ? "açık" : "örtü");
    }

    /** Ekran soruları: hedefli sorgular, yenileme başına önbellekli. */
    private final class NodeProbe implements C2Rules.Probe {
        private final List<AccessibilityNodeInfo> roots;
        private final List<AccessibilityNodeInfo> tabs;
        private final Map<String, Boolean> ids = new HashMap<>();
        private final Map<String, Boolean> texts = new HashMap<>();
        private Integer selected;
        private boolean selectedRead;

        NodeProbe(List<AccessibilityNodeInfo> roots, List<AccessibilityNodeInfo> tabs) {
            this.roots = roots;
            this.tabs = tabs;
        }

        @Override
        public Integer selectedTab() {
            if (!selectedRead) {
                selectedRead = true;
                if (tabs != null) {
                    for (int i = 0; i < TAB_COUNT && selected == null; i++) {
                        if (hasSelected(tabs.get(i), 3)) selected = i;
                    }
                }
            }
            return selected;
        }

        @Override
        public boolean hasId(String id) {
            Boolean v = ids.get(id);
            if (v != null) return v;
            boolean found = false;
            for (AccessibilityNodeInfo r : roots) {
                CharSequence pkg = r.getPackageName();
                List<AccessibilityNodeInfo> n = r.findAccessibilityNodeInfosByViewId(pkg + ":id/" + id);
                if (n != null) {
                    for (AccessibilityNodeInfo x : n) {
                        if (x.isVisibleToUser()) {
                            found = true;
                            break;
                        }
                    }
                }
                if (found) break;
            }
            ids.put(id, found);
            return found;
        }

        @Override
        public boolean hasText(String text) {
            Boolean v = texts.get(text);
            if (v != null) return v;
            boolean found = false;
            for (AccessibilityNodeInfo r : roots) {
                if (C2LockService.hasText(r, text)) {
                    found = true;
                    break;
                }
            }
            texts.put(text, found);
            return found;
        }

        @Override
        public String activityClass() {
            return lastC2Class;
        }
    }

    private void leaveTarget() {
        if (targetInFront) hideRecorderButton();
        targetInFront = false;
        lastSlots = null;
        lastSafeNode = null;
        lastSafeRect = null;
        lastTabs = null;
        lastDecisionKey = null;
        handler.removeCallbacks(heartbeat);
        hideCover();
    }

    // ---------------------------------------------------------------- yönlendirme

    /** Kapalı ekrandan çık: sekmeyse Sohbet sekmesine tıkla, değilse geri. */
    private void redirect(C2Rules.Rule rule, List<AccessibilityNodeInfo> tabs, String why) {
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirectAt < 1200) return;
        lastRedirectAt = now;
        if (C2Recorder.INSTANCE.getArmed() && now - lastAutoDumpAt > 5000) {
            // Kapalı ekran: yönlendirmeden hemen önceki ağacı kaydet (kural dosyası için).
            lastAutoDumpAt = now;
            recordC2("otomatik: yönlendirme öncesi (" + why + ")");
        }
        boolean tabRule = rule != null && (rule.getSelectedTab() != null || !rule.getTextsAll().isEmpty());
        EventLog.INSTANCE.log(this, EventLog.REDIRECT, lastTargetRoots.isEmpty() ? null : lastTargetRoots.get(0).getPackageName(),
                lastC2Class, why, null, tabs != null && tabRule ? "Sohbet sekmesine tıkla" : "geri");
        if (tabs != null && tabRule) {
            AccessibilityNodeInfo safe = tabs.get(SAFE_TAB);
            if (!clickNodeOrAncestor(safe)) tap(bounds(safe));
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
    }

    /** Kapalı sekmeye dokunulduğu anda: örtüyü önleyici olarak aç, taramayı beklemeden Sohbet'e geç. */
    private void fastRedirect() {
        long now = SystemClock.uptimeMillis();
        if (lastTargetWin != null) {
            preemptedAt = now;
            showCover(lastTargetWin, getString(R.string.cover_tab));
        }
        if (now - lastFastRedirectAt < 300) return;
        lastFastRedirectAt = now;
        EventLog.INSTANCE.log(this, EventLog.REDIRECT, null, lastC2Class, "kapalı sekmeye dokunuş",
                null, "önleyici örtü + hızlı yönlendirme");
        AccessibilityNodeInfo safe = lastSafeNode;
        boolean done = false;
        if (safe != null && safe.refresh()) done = clickNodeOrAncestor(safe);
        if (!done && lastSafeRect != null) tap(lastSafeRect);
        scheduleRefresh(0);
    }

    // ---------------------------------------------------------------- örtü

    /** Örtü penceresi C2 öne gelmeden bir kez eklenip gizli tutulur: gerektiğinde bir karede açılır. */
    private void attachCover() {
        if (wm == null || cover != null) return;
        try {
            View v = createCover();
            v.setVisibility(View.GONE);
            wm.addView(v, coverParams(null, false));
            cover = v;
        } catch (RuntimeException e) {
            cover = null;
        }
    }

    private void showCover(Rect win, String label) {
        if (cover == null) attachCover();
        if (cover == null) return;
        coverLabel.setText(label);
        try {
            cover.setVisibility(View.VISIBLE);
            wm.updateViewLayout(cover, coverParams(win, true));
            if (!coverShown) {
                EventLog.INSTANCE.log(this, EventLog.C2_COVER, null, lastC2Class, "örtü açıldı", label, "");
            }
            coverShown = true;
        } catch (RuntimeException e) {
            cover = null;
            coverShown = false;
        }
    }

    private void hideCover() {
        if (cover == null || !coverShown) return;
        coverShown = false;
        try {
            cover.setVisibility(View.GONE);
            wm.updateViewLayout(cover, coverParams(null, false));
        } catch (RuntimeException e) {
            cover = null;
        }
    }

    private void removeCover() {
        if (cover != null && wm != null) {
            try {
                wm.removeView(cover);
            } catch (RuntimeException ignored) {
            }
        }
        cover = null;
        coverShown = false;
    }

    private View createCover() {
        Context ui = new ContextThemeWrapper(this, com.volkan.core.R.style.Theme_C2MKilit_Overlay);
        FrameLayout root = new FrameLayout(ui);
        root.setBackgroundColor(0xFF0B1020); // opak: alttaki içerik hiç görünmesin
        // Tıklanabilir kök dokunuşu kendisi tüketir: alttaki ekrana geçmez.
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
        col.addView(icon, new LinearLayout.LayoutParams(dp(64), dp(64)));

        TextView title = new TextView(ui);
        title.setText(R.string.cover_title);
        title.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_on_bg));
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(16);
        col.addView(title, tl);

        coverLabel = new TextView(ui);
        coverLabel.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_muted));
        coverLabel.setTextSize(16);
        coverLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ll.topMargin = dp(8);
        col.addView(coverLabel, ll);

        TextView back = new TextView(ui);
        back.setText(R.string.cover_back);
        back.setTextSize(16);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setFocusable(true);
        back.setTextColor(ui.getColor(com.volkan.core.R.color.overlay_on_primary));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(28));
        bg.setColor(ui.getColor(com.volkan.core.R.color.overlay_primary));
        back.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), bg, null));
        back.setOnClickListener(v -> {
            EventLog.INSTANCE.log(this, EventLog.REDIRECT, null, lastC2Class, "Sohbet'e dön düğmesi", null, "");
            List<AccessibilityNodeInfo> t = lastTabs;
            if (t != null && t.get(SAFE_TAB).refresh()) {
                AccessibilityNodeInfo safe = t.get(SAFE_TAB);
                if (!clickNodeOrAncestor(safe)) tap(bounds(safe));
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK);
            }
            scheduleRefresh(0);
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        bl.topMargin = dp(32);
        col.addView(back, bl);

        root.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return root;
    }

    /** C2 penceresinin sınırları (ekran koordinatı); konum kovalanmaz, pencere boyutu sabittir. */
    private WindowManager.LayoutParams coverParams(Rect win, boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        boolean full = win == null || win.isEmpty();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                full ? WindowManager.LayoutParams.MATCH_PARENT : win.width(),
                full ? WindowManager.LayoutParams.MATCH_PARENT : win.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = full ? 0 : win.left;
        lp.y = full ? 0 : win.top;
        lp.windowAnimations = 0;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        if (Build.VERSION.SDK_INT >= 30) {
            // x / y doğrudan ekran koordinatı: sistem çubukları ve klavye örtüyü itmesin.
            lp.setFitInsetsTypes(0);
            lp.setFitInsetsSides(0);
            lp.setFitInsetsIgnoringVisibility(true);
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }

    // ---------------------------------------------------------------- sekmeler ve yardımcılar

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

    /** C2'nin pencere değişimi: sınıf adını sakla ve günlüğe yaz (ayar paketlerini GuardEngine yazar). */
    private void noteWindowClass(String pkg, CharSequence cls) {
        if (!isTarget(this, pkg)) return;
        lastC2Class = cls != null ? cls.toString() : "";
        EventLog.INSTANCE.window(this, pkg, cls);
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

    /**
     * Tıklanan / seçilen görünüm kapalı bir sekmenin diliminde mi? Olay sekme içeriği çizilmeden
     * önce gelir: örtü önleyici olarak hemen açılır.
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
        for (int idx : blockedTabs) {
            if (cx >= slots[idx].left && cx < slots[idx].right) return true;
        }
        return false;
    }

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
