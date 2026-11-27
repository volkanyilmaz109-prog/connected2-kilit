package com.volkan.core

/**
 * Panelin ne zaman kilitleneceği. Arayüzden ayrı tutuldu ki birim testiyle sınansın.
 *
 * - Ekran dönmesi, tema / yazı boyutu değişimi gibi yapılandırma değişimleri kilitlemez.
 * - Uygulamadan gerçekten çıkınca (ana ekran, başka uygulama) hemen kilitlenir.
 * - Uygulamanın kendi açtığı ekranlar (ayar sayfası, dosya seçici, paylaşım sayfası) "geçici
 *   çıkış"tır. Dönüşte yalnızca süre dolduysa kilitlenir.
 */
object LockPolicy {
    /** Dosya seçici ve paylaşım sayfası gibi kısa çıkışlar için en uzun süre. */
    const val SHORT_LEAVE_MS = 2 * 60_000L

    enum class Reason {
        /** Uygulamanın açtığı ayar ekranı: serbest süre dolduysa kilitlenir. */
        Settings,
        /** Güncellemenin kurulum ekranı: güncelleme serbest süresi dolduysa kilitlenir. */
        Install,
        /** Dosya seçici: kısa süre sınırı. */
        Picker,
        /** Android paylaşım sayfası: kısa süre sınırı. */
        Share,
    }

    /** [atMs]: çıkış anı, SystemClock.elapsedRealtime(). */
    data class Leave(val reason: Reason, val atMs: Long)

    /** ON_STOP: kilitlensin mi? */
    fun lockOnStop(changingConfigurations: Boolean, leave: Leave?): Boolean =
        !changingConfigurations && leave == null

    /** ON_START (geçici çıkıştan dönüş): kilitlensin mi? */
    fun lockOnStart(leave: Leave?, nowMs: Long, graceRemainingMs: Long): Boolean = when (leave?.reason) {
        null -> false
        Reason.Settings, Reason.Install -> graceRemainingMs <= 0L
        Reason.Picker, Reason.Share -> nowMs - leave.atMs > SHORT_LEAVE_MS || nowMs < leave.atMs
    }
}
