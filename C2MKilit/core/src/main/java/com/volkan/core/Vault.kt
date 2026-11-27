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
    /** Geçici korumasızlığın süresi (bekleme süresi dolup "Uygula"ya basılınca başlar). */
    const val GRACE_MS = 10 * 60_000L
    private const val KEY_GRACE_PROGRESS = "grace_progress"
    private const val KEY_LOCK_PROGRESS = "lock_progress"
    private const val KEY_LOCK_DURATION = "lock_duration"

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
            .remove(KEY_LOCK_PROGRESS)
            .putLong(Prefs.KEY_LOCK_UNTIL, 0)
            .apply()
        // Şifreyi girmek silme korumasını kendiliğinden kapatmaz. Korumayı geçici kapatmak da
        // bir gevşetme: bekleme süresinden sonra yürürlüğe girer (Commitments.KIND_UNGUARD).
    }

    /**
     * Yanlış şifre: 5 denemeden sonra giderek uzayan bekleme. Bekleme cihaz saatiyle değil
     * [Progress] ile ölçülür: saati ileri almak beklemeyi bitirmez (B3).
     */
    fun registerFailure(ctx: Context) {
        val p = prefs(ctx)
        val fails = p.getInt(Prefs.KEY_FAILS, 0) + 1
        val edit = p.edit().putInt(Prefs.KEY_FAILS, fails)
        if (fails >= FREE_ATTEMPTS) {
            val factor = 1L shl minOf(fails - FREE_ATTEMPTS, 7) // 30 sn → en fazla 64 dk
            edit.putString(KEY_LOCK_PROGRESS, Progress.start(DelayClock.now(ctx)).encode())
                .putLong(KEY_LOCK_DURATION, 30_000L * factor)
        }
        edit.apply()
    }

    fun lockoutRemainingMs(ctx: Context): Long {
        val p = prefs(ctx)
        val progress = Progress.decode(p.getString(KEY_LOCK_PROGRESS, null)) ?: return 0
        val done = progress.observe(DelayClock.now(ctx)).accumulated
        return (p.getLong(KEY_LOCK_DURATION, 0) - done).coerceAtLeast(0)
    }

    /** Geçici korumasızlığın kalan süresi (Commitments.KIND_UNGUARD süresi dolup başlatıldıysa). */
    fun graceRemainingMs(ctx: Context): Long {
        val progress = Progress.decode(prefs(ctx).getString(KEY_GRACE_PROGRESS, null)) ?: return 0
        return (GRACE_MS - progress.observe(DelayClock.now(ctx)).accumulated).coerceAtLeast(0)
    }

    /**
     * Sayaçların ilerlemesini kaydet: yeniden başlatmadan önce geçen süre kaybolmasın
     * (geçici korumasızlık uzamasın). Servis ara sıra çağırır.
     */
    @JvmStatic
    fun observeTimers(ctx: Context) {
        val p = prefs(ctx)
        val now = DelayClock.now(ctx)
        val e = p.edit()
        for (key in listOf(KEY_GRACE_PROGRESS, KEY_LOCK_PROGRESS)) {
            Progress.decode(p.getString(key, null))?.let { e.putString(key, it.observe(now).encode()) }
        }
        e.apply()
        Commitments.observeAll(ctx)
    }

    /** Korumayı [GRACE_MS] boyunca kapatır. Yalnızca süresi dolmuş bir gecikmeli istekten çağrılır. */
    fun startGrace(ctx: Context) {
        prefs(ctx).edit().putString(KEY_GRACE_PROGRESS, Progress.start(DelayClock.now(ctx)).encode()).apply()
    }

    fun endGrace(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_GRACE_PROGRESS)
            .putLong(Prefs.KEY_GRACE_UNTIL, 0)
            .putBoolean(Prefs.KEY_UPDATE_GRACE, false)
            .apply()
    }

    fun isStrict(ctx: Context): Boolean = prefs(ctx).getBoolean(Prefs.KEY_STRICT, true)

    /** Açmak anında; kapatmak gecikmeli istekle (Commitments.KIND_STRICT_OFF) yapılır. */
    fun setStrict(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(Prefs.KEY_STRICT, on).apply()
    }

    /** Sıkı mod şu an etkin mi: açık, şifre kurulmuş ve serbest süre yok. Servis sık çağırır. */
    @JvmStatic
    fun isStrictActive(ctx: Context): Boolean {
        val p = prefs(ctx)
        return p.getBoolean(Prefs.KEY_STRICT, true) &&
            p.contains(Prefs.KEY_PASS_HASH) &&
            graceRemainingMs(ctx) == 0L
    }

    /**
     * Servis bağlanınca: 5.0-faz0 ve öncesi güncelleme kurulumu için serbest süre açıyordu;
     * o bayrak kaldıysa süreyi kapat. Yeni sürümler serbest süre açmaz (GuardEngine.pauseInstallerForUpdate).
     */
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
