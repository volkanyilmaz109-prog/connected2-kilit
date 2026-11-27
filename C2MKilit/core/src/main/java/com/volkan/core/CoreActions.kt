package com.volkan.core

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper

/** İki uygulamada ortak gecikmeli işlerin süresi dolunca yaptıkları. */
internal object CoreActions {
    fun register() {
        Commitments.register(Commitments.KIND_STRICT_OFF) { ctx, _ -> Vault.setStrict(ctx, false) }
        Commitments.register(Commitments.KIND_UNGUARD) { ctx, _ -> Vault.startGrace(ctx) }
        Commitments.register(Commitments.KIND_SHORTEN_DELAY) { ctx, arg ->
            arg.toLongOrNull()?.let { Prefs.of(ctx).edit().putLong(Commitments.KEY_DELAY, it).apply() }
        }
        // "Uygulamayı kaldır": istek → bekleme → uygulama kendi yöneticiliğini kaldırır → kaldırma
        // ekranı açılır; o ekran için korumasız süre açılır.
        Commitments.register(Commitments.KIND_UNINSTALL) { ctx, _ ->
            try {
                ctx.getSystemService(DevicePolicyManager::class.java)
                    ?.removeActiveAdmin(ComponentName(ctx, GuardAdminReceiver::class.java))
            } catch (e: RuntimeException) {
                // Yönetici zaten kapalı
            }
            Vault.startGrace(ctx)
            // Yönetici yetkisinin kalkması birkaç yüz ms sürebilir; kaldırma ekranını sonra aç.
            Handler(Looper.getMainLooper()).postDelayed({
                Sys.open(ctx, Intent(Intent.ACTION_DELETE, Uri.parse("package:" + ctx.packageName)))
            }, 1500)
        }
    }
}
