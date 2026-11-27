package com.volkan.c2mblocker

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast

/** Sistem ayarları, izin durumları ve pano işlemleri. */
object Sys {
    /**
     * VOCD'nin kendi açtığı bir ekrana (ayar, dosya seçici, paylaşım) geçici çıkış: nedeni ve
     * zamanı. Panel dönüşte buna bakarak kilitlenip kilitlenmeyeceğine karar verir (LockPolicy).
     */
    @Volatile
    var leave: LockPolicy.Leave? = null

    fun markLeaving(reason: LockPolicy.Reason) {
        leave = LockPolicy.Leave(reason, SystemClock.elapsedRealtime())
    }

    /**
     * Bu süreç için rastgele bir kimlik. Panelin "açık" durumu bununla kaydedilir: süreç
     * öldürülüp etkinlik geri yüklenirse kimlik tutmaz ve panel kilitli açılır.
     */
    val processToken: String = java.util.UUID.randomUUID().toString()

    fun isServiceEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val cn = ComponentName(ctx, BlockerService::class.java)
        return enabled.contains(cn.flattenToString()) || enabled.contains(cn.flattenToShortString())
    }

    fun isIgnoringBattery(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true

    fun openAccessibility(ctx: Context) = open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openAppInfo(ctx: Context) =
        open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))

    fun requestIgnoreBattery(ctx: Context) {
        if (isIgnoringBattery(ctx)) return
        val ok = open(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
        if (!ok) open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    fun openAutostart(ctx: Context) {
        val miui = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        if (!open(ctx, miui)) {
            Toast.makeText(ctx, "Otomatik başlatma ekranı yok; uygulama bilgisinden kontrol et", Toast.LENGTH_LONG).show()
            openAppInfo(ctx)
        }
    }

    private fun open(ctx: Context, intent: Intent): Boolean = try {
        markLeaving(LockPolicy.Reason.Settings)
        Vault.extendGrace(ctx, Vault.SETTINGS_GRACE_MS) // VOCD'nin açtığı ayar ekranını sıkı mod engellemesin
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: RuntimeException) {
        leave = null
        false
    }

    /** Güncelleme kurulumu için "bilinmeyen uygulamaları yükle" izni. */
    fun openUnknownSources(ctx: Context) =
        open(ctx, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)))

    fun openUrl(ctx: Context, url: String) = open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    /** Ağ ayarları: Özel DNS buradan (Xiaomi'de "Bağlantı ve paylaşım" altından) açılır. */
    fun openNetworkSettings(ctx: Context) {
        if (!open(ctx, Intent(Settings.ACTION_WIRELESS_SETTINGS))) open(ctx, Intent(Settings.ACTION_SETTINGS))
    }

    /** Android 9+: Özel DNS'in kullandığı sunucu adı; kapalı ya da "otomatik" ise null. */
    fun privateDnsHost(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        // VPN açıkken etkin ağ VPN'in kendisi oluyor ve onun bilgisinde Özel DNS adı yer almıyor.
        // Önce etkin ağa, sonra telefonun gerçek (Wi-Fi / mobil) ağlarına bak.
        return try {
            cm.getLinkProperties(cm.activeNetwork)?.privateDnsServerName
                ?: @Suppress("DEPRECATION") cm.allNetworks.firstNotNullOfOrNull { n ->
                    val caps = cm.getNetworkCapabilities(n)
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null
                    else cm.getLinkProperties(n)?.privateDnsServerName
                }
        } catch (e: RuntimeException) {
            null
        }
    }

    /** Bir VPN bağlı mı? VPN trafiği kendi DNS'iyle çözdüğü için Özel DNS filtresi devre dışı kalabilir. */
    fun vpnActive(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        return try {
            @Suppress("DEPRECATION")
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        } catch (e: RuntimeException) {
            false
        }
    }

    /**
     * Uygulama klasöründeki bir metin dosyasını Android'in paylaşım sayfasıyla paylaş. Serbest
     * süre açmaz (sıkı mod korumayı sürdürür); paylaşımdan kısa sürede dönülürse panel açık kalır.
     */
    fun shareFile(ctx: Context, file: java.io.File, title: String) {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(title, uri)
        try {
            markLeaving(LockPolicy.Reason.Share)
            ctx.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            leave = null
            Toast.makeText(ctx, "Paylaşım açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    fun copyText(ctx: Context, label: String, text: String) {
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Kopyalandı", Toast.LENGTH_SHORT).show()
    }

    fun copySecret(ctx: Context, text: String) {
        val clip = ClipData.newPlainText("VOCD şifresi", text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true) // Android 13+: önizlemede gizle
        }
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Kopyalandı", Toast.LENGTH_SHORT).show()
    }

    fun pasteText(ctx: Context): String? =
        ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(ctx)?.toString()
}
