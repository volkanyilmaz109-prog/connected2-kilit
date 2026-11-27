package com.volkan.core

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Faz 6: ADB ile bir kez verilen WRITE_SECURE_SETTINGS izniyle kendini onarma.
 *
 *     adb shell pm grant <paket> android.permission.WRITE_SECURE_SETTINGS
 *
 * - Erişilebilirlik servisi listeden çıkarılırsa geri yazılır. Liste iki nokta üst üste (:) ile
 *   ayrılmıştır; mevcut değere EKLENİR, başka servisler (ekran okuyucu, diğer uygulamalar)
 *   silinmez; bileşen zaten varsa yazılmaz (B9). Her onarım olay günlüğüne HEAL olarak yazılır.
 * - İsteğe bağlı: diğer uygulamanın (VOCD ↔ VOC2) servisi de onarılır. Durmaya zorlanan
 *   uygulama kendi alarmını alamadığı için karşılıklı koruma gerekli.
 * - İsteğe bağlı: geliştirici seçenekleri (ve USB hata ayıklama) kapalı tutulur.
 * - Tetikleyiciler: ayar değişimi (ContentObserver), açılış (BOOT_COMPLETED) ve 15 dk'lık alarm.
 * - Geçici korumasızlık sırasında onarım yapılmaz. Kapatmak gecikmeli (Faz 3).
 */
object Healer {
    private const val KEY_SELF = "heal_self"
    private const val KEY_PARTNER = "heal_partner"
    private const val KEY_DEVOPTS = "heal_devopts"
    const val KIND_SELF_OFF = "heal_self_off"
    const val KIND_PARTNER_OFF = "heal_partner_off"
    const val KIND_DEVOPTS_OFF = "heal_devopts_off"
    private const val ALARM_MS = 15 * 60_000L

    private val extras = CopyOnWriteArrayList<(Context) -> Unit>()
    private val observedUris = CopyOnWriteArrayList<String>()
    @Volatile private var installed = false

    /** Uygulamaya özel ek onarım (ör. VOCD'de Özel DNS); ayar değişince ve alarmda çağrılır. */
    fun addExtra(observeGlobalKeys: List<String>, heal: (Context) -> Unit) {
        extras += heal
        observedUris += observeGlobalKeys
    }

    fun canWriteSecure(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun grantCommand(ctx: Context) = "adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS"

    fun selfOn(ctx: Context) = Prefs.of(ctx).getBoolean(KEY_SELF, true)
    fun partnerOn(ctx: Context) = Prefs.of(ctx).getBoolean(KEY_PARTNER, false)
    fun devOptsOn(ctx: Context) = Prefs.of(ctx).getBoolean(KEY_DEVOPTS, false)

    /** Açmak anında; kapatmak gecikmeli istekle ([register] edilen türler). */
    fun setSelf(ctx: Context, on: Boolean) = put(ctx, KEY_SELF, on)
    fun setPartner(ctx: Context, on: Boolean) = put(ctx, KEY_PARTNER, on)
    fun setDevOpts(ctx: Context, on: Boolean) = put(ctx, KEY_DEVOPTS, on)

    private fun put(ctx: Context, key: String, on: Boolean) {
        Prefs.of(ctx).edit().putBoolean(key, on).apply()
        if (on) heal(ctx, "ayar açıldı")
    }

    /** Diğer uygulama kurulu mu (VOCD ↔ VOC2). */
    fun partnerInstalled(ctx: Context): Boolean {
        val pkg = Core.config.partnerService?.substringBefore('/') ?: return false
        return try {
            ctx.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** Uygulama başlarken (Application.onCreate). */
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        Commitments.register(KIND_SELF_OFF) { c, _ -> Prefs.of(c).edit().putBoolean(KEY_SELF, false).apply() }
        Commitments.register(KIND_PARTNER_OFF) { c, _ -> Prefs.of(c).edit().putBoolean(KEY_PARTNER, false).apply() }
        Commitments.register(KIND_DEVOPTS_OFF) { c, _ -> Prefs.of(c).edit().putBoolean(KEY_DEVOPTS, false).apply() }

        val handler = Handler(Looper.getMainLooper())
        val healSoon = Runnable { heal(app, "ayar değişti") }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                // Peş peşe değişimleri tek onarımda topla.
                handler.removeCallbacks(healSoon)
                handler.postDelayed(healSoon, 300)
            }
        }
        val cr = app.contentResolver
        try {
            cr.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, observer)
            for (key in observedUris) cr.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        } catch (e: RuntimeException) {
            // Gözlemci kurulamazsa alarm yine çalışır.
        }
        scheduleAlarm(app)
        heal(app, "başlangıç")
    }

    private fun scheduleAlarm(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, HealReceiver::class.java).setAction(HealReceiver.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + ALARM_MS, ALARM_MS, pi)
    }

    /** Onarım. İzin yoksa hiçbir şey yapmaz. */
    @JvmStatic
    fun heal(ctx: Context, why: String) {
        if (!canWriteSecure(ctx)) return
        if (Vault.graceRemainingMs(ctx) > 0) return // geçici korumasızlık: bilerek kapatılabilsin
        val cr = ctx.contentResolver
        try {
            val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            var next: String? = cur
            if (selfOn(ctx)) {
                val own = ComponentName(ctx, Core.config.serviceClass).flattenToString()
                next = addService(next, own) ?: next
            }
            val partner = Core.config.partnerService
            if (partner != null && partnerOn(ctx) && partnerInstalled(ctx)) next = addService(next, partner) ?: next
            if (next != cur) {
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                EventLog.log(ctx, EventLog.HEAL, ctx.packageName, null, "erişilebilirlik", null, "servis geri açıldı ($why)")
            }
            if (devOptsOn(ctx)) {
                val dev = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
                val adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0)
                if (dev != 0 || adb != 0) {
                    Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 0)
                    Settings.Global.putInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
                    EventLog.log(ctx, EventLog.HEAL, ctx.packageName, null, "geliştirici seçenekleri", null, "kapatıldı ($why)")
                }
            }
        } catch (e: RuntimeException) {
            EventLog.log(ctx, EventLog.HEAL, ctx.packageName, null, "onarım başarısız", e.javaClass.simpleName, why)
        }
        for (f in extras) runCatching { f(ctx) }
    }

    /**
     * Erişilebilirlik listesine bileşen ekler (B9). Zaten varsa (tam ya da kısa adla, büyük /
     * küçük harf önemsiz) null döner: yazılmaz. Başka servisler korunur.
     */
    internal fun addService(list: String?, component: String): String? {
        val items = list.orEmpty().split(':').map { it.trim() }.filter { it.isNotEmpty() }
        val short = shortForm(component)
        if (items.any { it.equals(component, ignoreCase = true) || it.equals(short, ignoreCase = true) }) return null
        return (items + component).joinToString(":")
    }

    /** "a.b/a.b.Svc" → "a.b/.Svc". */
    internal fun shortForm(component: String): String {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/')
        return if (cls.startsWith("$pkg.")) "$pkg/${cls.removePrefix(pkg)}" else component
    }
}

/** Açılışta ve 15 dk'lık alarmda onarım (uygulama süreci öldürülmüş olsa da). */
class HealReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Healer.heal(context, if (intent.action == Intent.ACTION_BOOT_COMPLETED) "açılış" else "alarm")
    }

    companion object {
        const val ACTION = "com.volkan.core.HEAL"
    }
}
