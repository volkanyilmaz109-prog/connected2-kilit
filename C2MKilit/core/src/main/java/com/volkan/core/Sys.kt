package com.volkan.core

import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
     * Uygulamanın kendi açtığı bir ekrana (ayar, dosya seçici, paylaşım) geçici çıkış: nedeni ve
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
        val cn = ComponentName(ctx, Core.config.serviceClass)
        return enabled.contains(cn.flattenToString()) || enabled.contains(cn.flattenToShortString())
    }

    /** Bu uygulamanın cihaz yöneticisi etkin mi. */
    fun isAdminActive(ctx: Context): Boolean = try {
        ctx.getSystemService(DevicePolicyManager::class.java)
            ?.isAdminActive(ComponentName(ctx, GuardAdminReceiver::class.java)) == true
    } catch (e: RuntimeException) {
        false
    }

    /** Cihaz yöneticisini etkinleştirme ekranı (kaldırmayı sistemde yönetici yetkisine bağlar). */
    fun openAddAdmin(ctx: Context): Boolean {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, GuardAdminReceiver::class.java))
            .putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                ctx.getString(R.string.core_admin_explanation, ctx.getString(R.string.app_name)),
            )
        return open(ctx, intent)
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

    /**
     * Uygulamanın kendi açtığı bir ekran (ayar, bağlantı): panel dönüşte hemen kilitlenmesin
     * (LockPolicy). Sıkı mod için serbest süre AÇMAZ: koruma yalnızca dört ekrana bakar ve
     * bunların hiçbiri buradan korumasız açılmaz. Erişilebilirlik ve "kısıtlı ayarlar" yalnızca
     * servis kapalıyken (kurulumda) gerekir; o sırada koruma zaten çalışmıyor.
     */
    fun open(ctx: Context, intent: Intent): Boolean = try {
        markLeaving(LockPolicy.Reason.Settings)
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
        val clip = ClipData.newPlainText(ctx.getString(R.string.core_secret_label, ctx.getString(R.string.app_name)), text)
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
