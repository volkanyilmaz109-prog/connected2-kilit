package com.volkan.c2mblocker

import com.volkan.c2mblocker.ui.SiteJobs
import com.volkan.core.Commitments
import com.volkan.core.EventLog

/** VOCD'ye özel gecikmeli işler (Faz 3). Eklemek anında; kapatmak / silmek bekler. */
object VocdActions {
    const val SITES_OFF = "sites_off"
    const val SITE_REMOVE = "site_remove"
    const val SITES_CLEAR = "sites_clear"
    const val APP_UNBLOCK = "app_unblock"

    /** Bekleyen isteklerde site adı açık yazılmaz (hatırlatıcı olmasın). */
    fun removeLabel(domain: String) =
        if ('.' in domain) "Siteyi sil: ${EventLog.maskHost(domain)}" else "Anahtar kelimeyi sil: ${EventLog.mask(domain)}"

    fun register() {
        Commitments.register(SITES_OFF) { ctx, _ -> SiteBlocklist.setEnabled(ctx, false) }
        // Dosya yazımı arka planda (SiteJobs), liste ekranı kendiliğinden yenilenir.
        Commitments.register(SITE_REMOVE) { ctx, arg -> SiteJobs.remove(ctx, arg) }
        Commitments.register(SITES_CLEAR) { ctx, _ -> SiteJobs.clear(ctx) }
        Commitments.register(APP_UNBLOCK) { ctx, arg -> AppBlocklist.remove(ctx, arg) }
        DnsLock.register()
    }
}
