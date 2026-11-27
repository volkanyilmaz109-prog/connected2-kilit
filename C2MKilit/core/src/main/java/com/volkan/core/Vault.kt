package com.volkan.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Ana şifre: rastgele 8 karakter (küçük harf ve rakam), cihazda yalnızca PBKDF2 özeti saklanır.
 * Yanlış denemelerde giderek uzayan bekleme süresi uygulanır.
 */
object Vault {
    const val LENGTH = 8
    // Birbirine benzeyen l / 1 ve o / 0 yok.
    private const val ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"
    private const val ITERATIONS = 20_000
    private const val FREE_ATTEMPTS = 5
    /** "Korumayı 10 dk kapat" düğmesi. */
    const val GRACE_MS = 10 * 60_000L
    /** Uygulamanın kendi açtığı ayar ekranı (pil, otomatik başlatma...) için. */
    const val SETTINGS_GRACE_MS = 3 * 60_000L
    /** Güncelleme kurulumu için; yeni sürüm başlayınca hemen kapanır. */
    const val UPDATE_GRACE_MS = 3 * 60_000L

    private val random = SecureRandom()

    private fun prefs(ctx: Context): SharedPreferences = Prefs.of(ctx)

    fun generate(): String = buildString {
        repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    /** Kullanıcının yapıştırdığı boşluk ve tireleri yok sayar. */
    fun normalize(input: String): String = input.filter { it.isLetterOrDigit() }

    fun hasPassword(ctx: Context): Boolean = prefs(ctx).contains(Prefs.KEY_PASS_HASH)

    fun setPassword(ctx: Context, password: String) {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        prefs(ctx).edit()
            .putString(Prefs.KEY_PASS_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(Prefs.KEY_PASS_HASH, Base64.encodeToString(hash(normalize(password), salt), Base64.NO_WRAP))
            .putInt(Prefs.KEY_FAILS, 0)
            .putLong(Prefs.KEY_LOCK_UNTIL, 0)
            .apply()
    }

    fun verify(ctx: Context, input: String): Boolean {
        val p = prefs(ctx)
        val salt = p.getString(Prefs.KEY_PASS_SALT, null) ?: return false
        val stored = p.getString(Prefs.KEY_PASS_HASH, null) ?: return false
        val saltBytes = Base64.decode(salt, Base64.NO_WRAP)
        val storedBytes = Base64.decode(stored, Base64.NO_WRAP)
        val typed = normalize(input)
        if (MessageDigest.isEqual(hash(typed, saltBytes), storedBytes)) return true
        // Yeni şifreler küçük harf; klavye ilk harfi büyük yazdıysa da kabul et.
        // Önceki sürümlerin büyük-küçük harfli şifreleri yukarıdaki birebir karşılaştırmayla açılır.
        val lower = typed.lowercase()
        return lower != typed && MessageDigest.isEqual(hash(lower, saltBytes), storedBytes)
    }

    fun registerSuccess(ctx: Context) {
        prefs(ctx).edit()
            .putInt(Prefs.KEY_FAILS, 0)
            .putLong(Prefs.KEY_LOCK_UNTIL, 0)
            .apply()
        // Şifreyi girmek silme korumasını kendiliğinden kapatmaz. Ayarlar sekmesindeki
        // "Korumayı 10 dk kapat" ya da uygulamanın açtığı ayar ekranları kısa süreli serbest bırakır.
    }

    fun registerFailure(ctx: Context) {
        val p = prefs(ctx)
        val fails = p.getInt(Prefs.KEY_FAILS, 0) + 1
        val edit = p.edit().putInt(Prefs.KEY_FAILS, fails)
        if (fails >= FREE_ATTEMPTS) {
            val factor = 1L shl minOf(fails - FREE_ATTEMPTS, 7) // 30 sn → en fazla 64 dk
            edit.putLong(Prefs.KEY_LOCK_UNTIL, System.currentTimeMillis() + 30_000L * factor)
        }
        edit.apply()
    }

    fun lockoutRemainingMs(ctx: Context): Long =
        (prefs(ctx).getLong(Prefs.KEY_LOCK_UNTIL, 0) - System.currentTimeMillis()).coerceAtLeast(0)

    /** Şifre girildikten sonra sıkı modun ayarları serbest bıraktığı süre. */
    fun graceRemainingMs(ctx: Context): Long =
        (prefs(ctx).getLong(Prefs.KEY_GRACE_UNTIL, 0) - System.currentTimeMillis()).coerceAtLeast(0)

    fun extendGrace(ctx: Context, ms: Long = GRACE_MS) {
        val until = System.currentTimeMillis() + ms
        val p = prefs(ctx)
        // Daha uzun süren bir serbest süreyi kısaltma.
        if (p.getLong(Prefs.KEY_GRACE_UNTIL, 0) >= until) return
        p.edit().putLong(Prefs.KEY_GRACE_UNTIL, until).apply()
    }

    fun startUpdateGrace(ctx: Context) {
        extendGrace(ctx, UPDATE_GRACE_MS)
        prefs(ctx).edit().putBoolean(Prefs.KEY_UPDATE_GRACE, true).apply()
    }

    fun endGrace(ctx: Context) {
        prefs(ctx).edit()
            .putLong(Prefs.KEY_GRACE_UNTIL, 0)
            .putBoolean(Prefs.KEY_UPDATE_GRACE, false)
            .apply()
    }

    fun isStrict(ctx: Context): Boolean = prefs(ctx).getBoolean(Prefs.KEY_STRICT, true)

    fun setStrict(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(Prefs.KEY_STRICT, on).apply()
    }

    /** Sıkı mod şu an etkin mi: açık, şifre kurulmuş ve serbest süre yok. Servis sık çağırır. */
    @JvmStatic
    fun isStrictActive(ctx: Context): Boolean {
        val p = prefs(ctx)
        return p.getBoolean(Prefs.KEY_STRICT, true) &&
            p.contains(Prefs.KEY_PASS_HASH) &&
            System.currentTimeMillis() > p.getLong(Prefs.KEY_GRACE_UNTIL, 0)
    }

    /** Servis bağlanınca: güncelleme kurulduysa kurulum için açılan serbest süreyi kapat. */
    @JvmStatic
    fun endUpdateGraceIfAny(ctx: Context) {
        val p = prefs(ctx)
        if (p.getBoolean(Prefs.KEY_UPDATE_GRACE, false)) {
            p.edit().putBoolean(Prefs.KEY_UPDATE_GRACE, false).putLong(Prefs.KEY_GRACE_UNTIL, 0).apply()
        }
    }

    private fun hash(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
