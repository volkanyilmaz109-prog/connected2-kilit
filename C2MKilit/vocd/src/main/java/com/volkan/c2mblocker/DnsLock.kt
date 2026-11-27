package com.volkan.c2mblocker

import android.content.Context
import android.provider.Settings
import com.volkan.core.Commitments
import com.volkan.core.EventLog
import com.volkan.core.Healer
import com.volkan.core.Prefs

/**
 * Faz 6: Özel DNS'i zorla (WRITE_SECURE_SETTINGS gerekir). Açıkken Android'in Özel DNS ayarı
 * seçilen filtreli sunucuya yazılır; değiştirilirse geri yazılır. Kapatmak gecikmeli; süre
 * dolunca açılmadan önceki ayar geri yüklenir. VPN açıkken Özel DNS atlanabilir (DNS kartı uyarır).
 */
object DnsLock {
    private const val MODE = "private_dns_mode"
    private const val SPEC = "private_dns_specifier"
    private const val KEY_ON = "dns_lock"
    private const val KEY_HOST = "dns_lock_host"
    private const val KEY_PREV_MODE = "dns_lock_prev_mode"
    private const val KEY_PREV_SPEC = "dns_lock_prev_spec"
    const val KIND_OFF = "dns_lock_off"

    /** Önerilen: yetişkin içerik filtresi, Google ve Bing'de güvenli arama da zorlanır. */
    const val DEFAULT_HOST = "adult-filter-dns.cleanbrowsing.org"

    fun isOn(ctx: Context) = Prefs.of(ctx).getBoolean(KEY_ON, false)
    fun host(ctx: Context): String = Prefs.of(ctx).getString(KEY_HOST, DEFAULT_HOST) ?: DEFAULT_HOST

    fun register() {
        Commitments.register(KIND_OFF) { ctx, _ -> disable(ctx) }
        Healer.addExtra(listOf(MODE, SPEC)) { ctx -> enforce(ctx) }
    }

    /** Açmak (ya da sunucuyu değiştirmek) anında. */
    fun enable(ctx: Context, host: String) {
        val cr = ctx.contentResolver
        val p = Prefs.of(ctx)
        val e = p.edit().putBoolean(KEY_ON, true).putString(KEY_HOST, host)
        if (!p.contains(KEY_PREV_MODE)) {
            e.putString(KEY_PREV_MODE, Settings.Global.getString(cr, MODE) ?: "")
                .putString(KEY_PREV_SPEC, Settings.Global.getString(cr, SPEC) ?: "")
        }
        e.apply()
        enforce(ctx)
    }

    fun enforce(ctx: Context) {
        if (!isOn(ctx) || !Healer.canWriteSecure(ctx)) return
        val cr = ctx.contentResolver
        val want = host(ctx)
        try {
            if (Settings.Global.getString(cr, MODE) != "hostname" || Settings.Global.getString(cr, SPEC) != want) {
                Settings.Global.putString(cr, SPEC, want)
                Settings.Global.putString(cr, MODE, "hostname")
                EventLog.log(ctx, EventLog.HEAL, ctx.packageName, null, "Özel DNS", null, "zorlandı")
            }
        } catch (e: RuntimeException) {
            EventLog.log(ctx, EventLog.HEAL, ctx.packageName, null, "Özel DNS yazılamadı", e.javaClass.simpleName, "")
        }
    }

    /** Gecikme dolunca: zorlamayı bırak, önceki ayarı geri yaz. */
    private fun disable(ctx: Context) {
        val p = Prefs.of(ctx)
        val prevMode = p.getString(KEY_PREV_MODE, "") ?: ""
        val prevSpec = p.getString(KEY_PREV_SPEC, "") ?: ""
        p.edit().putBoolean(KEY_ON, false).remove(KEY_PREV_MODE).remove(KEY_PREV_SPEC).apply()
        if (!Healer.canWriteSecure(ctx)) return
        val cr = ctx.contentResolver
        try {
            if (prevSpec.isNotEmpty()) Settings.Global.putString(cr, SPEC, prevSpec)
            Settings.Global.putString(cr, MODE, prevMode.ifEmpty { "opportunistic" })
            EventLog.log(ctx, EventLog.HEAL, ctx.packageName, null, "Özel DNS", null, "önceki ayar geri yüklendi")
        } catch (e: RuntimeException) {
            // izin geri alınmış olabilir
        }
    }
}
