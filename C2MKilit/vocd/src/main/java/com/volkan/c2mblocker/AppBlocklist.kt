package com.volkan.c2mblocker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.volkan.core.Prefs

/**
 * "Uygulama engelle" listesi (Faz 5). Listedeki bir uygulama öne gelince engel katmanı tüm
 * uygulamayı kaplar. Alan adı engelinin kapatamadığı içerik uygulamaları için. Eklemek anında,
 * çıkarmak gecikmeli (VocdActions.APP_UNBLOCK).
 */
object AppBlocklist {
    private const val KEY = "blocked_apps"

    @Volatile
    private var cache: Set<String>? = null

    @JvmStatic
    fun all(ctx: Context): Set<String> = cache ?: Prefs.of(ctx).getString(KEY, "").orEmpty()
        .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet().also { cache = it }

    @JvmStatic
    fun contains(ctx: Context, pkg: String): Boolean = pkg in all(ctx)

    fun add(ctx: Context, pkg: String) = save(ctx, all(ctx) + pkg)

    fun remove(ctx: Context, pkg: String) = save(ctx, all(ctx) - pkg)

    private fun save(ctx: Context, set: Set<String>) {
        cache = set
        Prefs.of(ctx).edit().putString(KEY, set.sorted().joinToString(",")).apply()
    }

    data class App(val pkg: String, val label: String)

    /** Ana ekranda simgesi olan uygulamalar (VOCD, VOC2 ve ayarlar hariç). Arka planda çağır. */
    fun launchable(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val list = try {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        } catch (e: RuntimeException) {
            emptyList()
        }
        return list.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg.startsWith("com.volkan.") || pkg == "com.android.settings") return@mapNotNull null
            App(pkg, ri.loadLabel(pm)?.toString() ?: pkg)
        }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }

    fun labelOf(ctx: Context, pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }
}
