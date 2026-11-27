package com.volkan.voc2

import android.content.Context
import com.volkan.core.GuardRules
import com.volkan.core.Prefs

/**
 * Kilitlenecek uygulama paketleri ve "son görülen uygulamalar" listesi. Kullanıcı C2'yi
 * açıp VOC2'ye dönünce listeden C2'nin paketini seçip hedefe ekleyebilir.
 */
object C2Targets {
    const val KEY_TARGETS = "targets"
    const val KEY_RECENT = "recent_pkgs"
    const val KEY_TABS_DETECTED = "tabs_detected"
    const val DEFAULT_TARGETS = "com.connected2.ozzy.c2m"
    const val MAX_RECENT = 5

    fun targets(ctx: Context): String =
        Prefs.of(ctx).getString(KEY_TARGETS, DEFAULT_TARGETS) ?: DEFAULT_TARGETS

    fun setTargets(ctx: Context, value: String) {
        Prefs.of(ctx).edit().putString(KEY_TARGETS, value.trim()).apply()
    }

    /** Gecikmeli istek türü: hedef listesini daraltmak (paket çıkarmak) bir gevşetme. */
    const val KIND_TARGETS_SET = "targets_set"

    fun parse(value: String): List<String> = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** Yeni liste eskisinden en az bir paket çıkarıyor mu (o zaman gecikmeli). */
    fun removesAny(old: String, new: String): Boolean = !parse(new).containsAll(parse(old))

    /** En yeni başta, en fazla [MAX_RECENT] farklı paket. */
    fun recent(ctx: Context): List<String> =
        Prefs.of(ctx).getString(KEY_RECENT, "").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** Servis çağırır: aday paketi listenin başına koyar; liste değişmediyse yazmaz. */
    @JvmStatic
    fun remember(ctx: Context, pkg: String) {
        val cur = recent(ctx)
        val next = pushRecent(cur, pkg, MAX_RECENT)
        if (next != cur) Prefs.of(ctx).edit().putString(KEY_RECENT, next.joinToString(",")).apply()
    }

    internal fun pushRecent(list: List<String>, pkg: String, max: Int): List<String> =
        (listOf(pkg) + list.filter { it != pkg }).take(max)

    /**
     * Hedef olarak önerilebilir mi? Ana ekran, son uygulamalar, klavye, ayarlar, kurulum aracı,
     * sistem arayüzü ve VOCD / VOC2'nin kendisi önerilmez.
     */
    @JvmStatic
    fun isCandidate(pkg: String, ownPkg: String, imePkg: String?): Boolean {
        if (pkg.isEmpty() || pkg == ownPkg || pkg == imePkg) return false
        if (pkg == "android" || pkg == "com.android.systemui" || pkg.startsWith("com.volkan.")) return false
        if (GuardRules.isGuardedPkg(pkg) || GuardRules.isLauncher(pkg)) return false // ayarlar, kurulum, ana ekran
        val p = pkg.lowercase()
        return !p.contains("inputmethod") && !p.contains("keyboard") && !p.contains("recents")
    }
}
