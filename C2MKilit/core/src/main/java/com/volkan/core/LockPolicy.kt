package com.volkan.core

/**
 * Panelin ne zaman kilitleneceği. Arayüzden ayrı tutuldu ki birim testiyle sınansın.
 *
 * - Ekran dönmesi, tema / yazı boyutu değişimi gibi yapılandırma değişimleri kilitlemez.
 * - Uygulamadan gerçekten çıkınca (ana ekran, başka uygulama) hemen kilitlenir.
 * - Uygulamanın kendi açtığı ekranlar (ayar sayfası, dosya seçici, paylaşım sayfası) "geçici
 *   çıkış"tır. Dönüşte yalnızca o çıkışın süresi dolduysa kilitlenir.
 */
object LockPolicy {
    /** Dosya seçici ve paylaşım sayfası gibi kısa çıkışlar için en uzun süre. */
    const val SHORT_LEAVE_MS = 2 * 60_000L

    /** Uygulamanın açtığı ayar ekranı (pil, otomatik başlatma, cihaz yöneticisi) ve kurulum ekranı için. */
    const val SETTINGS_LEAVE_MS = 3 * 60_000L

    enum class Reason {
        /** Uygulamanın açtığı ayar ekranı. */
        Settings,
        /** Güncellemenin kurulum ekranı (kurulursa uygulama yeniden başlar ve zaten kilitli açılır). */
        Install,
        /** Dosya seçici. */
        Picker,
        /** Android paylaşım sayfası. */
        Share,
    }

    /** [atMs]: çıkış anı, SystemClock.elapsedRealtime(). */
    data class Leave(val reason: Reason, val atMs: Long)

    fun limitMs(reason: Reason): Long = when (reason) {
        Reason.Settings, Reason.Install -> SETTINGS_LEAVE_MS
        Reason.Picker, Reason.Share -> SHORT_LEAVE_MS
    }

    /** ON_STOP: kilitlensin mi? */
    fun lockOnStop(changingConfigurations: Boolean, leave: Leave?): Boolean =
        !changingConfigurations && leave == null

    /** ON_START (geçici çıkıştan dönüş): süre dolduysa kilitlenir. Saat geri gitmiş görünüyorsa da. */
    fun lockOnStart(leave: Leave?, nowMs: Long): Boolean {
        if (leave == null) return false
        return nowMs - leave.atMs > limitMs(leave.reason) || nowMs < leave.atMs
    }
}
