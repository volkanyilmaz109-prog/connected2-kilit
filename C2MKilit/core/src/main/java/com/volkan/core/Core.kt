package com.volkan.core

import android.content.Context
import android.content.SharedPreferences

/**
 * Ortak kütüphanenin uygulamaya göre değişen ayarları. Her uygulama (VOCD, VOC2) kendi
 * Application.onCreate'inde [Core.init] ile verir. Metinler (uygulama adı, işaret metni)
 * kaynak dosyasından gelir: uygulamanın strings.xml'i kütüphanedekini ezer.
 */
data class AppConfig(
    /** SharedPreferences adı. VOCD'de "c2m_blocker" kalır: şifre ve ayarlar bu adla saklı. */
    val prefsName: String,
    /** Bu uygulamanın erişilebilirlik servisi. */
    val serviceClass: Class<*>,
    val versionName: String,
    val versionCode: Int,
    /** GitHub sürüm etiketinin öneki: VOCD "v" (v5.0), VOC2 "voc2-v" (voc2-v1.0). */
    val releaseTagPrefix: String,
    /** Sürümdeki APK adının öneki: "VOCD-" → VOCD-v5.0.apk. */
    val apkPrefix: String,
    /** Diğer uygulamanın erişilebilirlik bileşeni (karşılıklı onarım, Faz 6), "paket/sınıf". */
    val partnerService: String? = null,
)

object Core {
    @Volatile
    private var cfg: AppConfig? = null

    @JvmStatic
    val config: AppConfig
        get() = cfg ?: error("Core.init çağrılmadı")

    @JvmStatic
    fun init(config: AppConfig) {
        cfg = config
        CoreActions.register()
    }
}

/** Her iki uygulamada da aynı adla tutulan tercih anahtarları. */
object Prefs {
    const val KEY_PASS_HASH = "pass_hash"
    const val KEY_PASS_SALT = "pass_salt"
    const val KEY_FAILS = "fails"
    const val KEY_LOCK_UNTIL = "lock_until"
    const val KEY_GRACE_UNTIL = "grace_until"
    const val KEY_STRICT = "strict"
    /** Güncelleme kurulurken açılan kısa serbest süre; yeni sürüm başlayınca kapanır. */
    const val KEY_UPDATE_GRACE = "update_grace"

    @JvmStatic
    fun of(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(Core.config.prefsName, Context.MODE_PRIVATE)
}
