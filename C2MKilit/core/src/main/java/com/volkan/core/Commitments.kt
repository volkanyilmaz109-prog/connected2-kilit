package com.volkan.core

import android.content.Context

/** Bekleyen bir gevşetme isteği. */
data class Pending(
    val id: String,
    /** İsteğin türü (Commitments.KIND_* ya da uygulamanın kendi türleri). */
    val kind: String,
    /** Türüne göre değer: silinecek site, yeni bekleme süresi... */
    val arg: String,
    /** Panelde gösterilecek kısa açıklama. */
    val label: String,
    val delayMs: Long,
    val progress: Progress,
    /** Süre dolunca kendiliğinden değil, kullanıcı "Uygula"ya basınca yürürlüğe girer. */
    val needsConfirm: Boolean,
) {
    fun remainingMs(now: ClockNow): Long = (delayMs - progress.observe(now).accumulated).coerceAtLeast(0)
    fun isDue(now: ClockNow): Boolean = remainingMs(now) == 0L
}

/**
 * Taahhüt kilidi (Faz 3). Her gevşetme (engeli ya da sıkı modu kapatmak, site silmek, geçici
 * korumasızlık, uygulamayı kaldırmak, bekleme süresini kısaltmak...) bekleme süresinden sonra
 * yürürlüğe girer; sıkılaştırmalar anında yapılır. İptal anındadır.
 *
 * Süre [Progress] ile ölçülür: cihaz saatini değiştirmek işe yaramaz. Süre dolunca bildirim
 * gelmez (bildirim bir hatırlatıcı olmasın); istek kullanıcı paneli açtığında uygulanır.
 *
 * Her uygulama kendi türlerinin ne yapacağını [register] ile bildirir.
 */
object Commitments {
    const val KEY_PENDING = "pending_actions"
    const val KEY_DELAY = "relax_delay_ms"

    const val HOUR = 3_600_000L
    const val DEFAULT_DELAY_MS = 24 * HOUR
    val DELAY_OPTIONS = listOf(6 * HOUR, 24 * HOUR, 72 * HOUR)

    // Ortak türler
    const val KIND_STRICT_OFF = "strict_off"
    const val KIND_UNGUARD = "unguard"
    const val KIND_UNINSTALL = "uninstall"
    const val KIND_SHORTEN_DELAY = "shorten_delay"

    private val handlers = HashMap<String, (Context, String) -> Unit>()
    private val lock = Any()

    /** Uygulama başlarken: bu tür süresi dolunca ne yapılacak. */
    @JvmStatic
    fun register(kind: String, apply: (Context, String) -> Unit) {
        synchronized(lock) { handlers[kind] = apply }
    }

    // ------------------------------------------------------------ bekleme süresi

    fun delayMs(ctx: Context): Long = Prefs.of(ctx).getLong(KEY_DELAY, DEFAULT_DELAY_MS)

    /** Uzatmak anında; kısaltmak mevcut süre kadar bekler. Sonuç: true ise hemen uygulandı. */
    fun changeDelay(ctx: Context, newMs: Long): Boolean {
        val cur = delayMs(ctx)
        if (newMs == cur) return true
        if (newMs > cur) {
            Prefs.of(ctx).edit().putLong(KEY_DELAY, newMs).apply()
            return true
        }
        request(ctx, KIND_SHORTEN_DELAY, newMs.toString(), "Bekleme süresini ${formatHours(newMs)} yap")
        return false
    }

    /** Kurulumda: ilk bekleme süresi (henüz şifre yokken anında). */
    fun setInitialDelay(ctx: Context, ms: Long) {
        Prefs.of(ctx).edit().putLong(KEY_DELAY, ms).apply()
    }

    // ------------------------------------------------------------ istekler

    fun list(ctx: Context): List<Pending> = synchronized(lock) { decode(Prefs.of(ctx).getString(KEY_PENDING, null)) }

    fun find(ctx: Context, kind: String, arg: String = ""): Pending? = list(ctx).firstOrNull { it.kind == kind && it.arg == arg }

    fun isPending(ctx: Context, kind: String, arg: String = ""): Boolean = find(ctx, kind, arg) != null

    /** Aynı tür ve değerde bekleyen varsa onu döndürür (süre yeniden başlamaz). */
    fun request(ctx: Context, kind: String, arg: String, label: String, needsConfirm: Boolean = false): Pending =
        synchronized(lock) {
            val cur = list(ctx)
            cur.firstOrNull { it.kind == kind && it.arg == arg }?.let { return it }
            val p = Pending(
                id = System.nanoTime().toString(36) + (cur.size + 1),
                kind = kind, arg = arg, label = label,
                delayMs = delayMs(ctx),
                progress = Progress.start(DelayClock.now(ctx)),
                needsConfirm = needsConfirm,
            )
            save(ctx, cur + p)
            EventLog.log(ctx, EventLog.INFO, ctx.packageName, null, "gecikmeli istek", kind, "bekliyor")
            p
        }

    fun cancel(ctx: Context, id: String) = synchronized(lock) {
        save(ctx, list(ctx).filterNot { it.id == id })
    }

    fun cancel(ctx: Context, kind: String, arg: String) = synchronized(lock) {
        save(ctx, list(ctx).filterNot { it.kind == kind && it.arg == arg })
    }

    /**
     * İlerlemeyi kaydet: yeniden başlatmadan önce biriken süre kaybolmasın. Panel açılınca ve
     * servis tarafından ara sıra çağrılır.
     */
    fun observeAll(ctx: Context) = synchronized(lock) {
        val cur = list(ctx)
        if (cur.isEmpty()) return@synchronized
        val now = DelayClock.now(ctx)
        save(ctx, cur.map { it.copy(progress = it.progress.observe(now)) })
    }

    /** Panel açılınca: süresi dolmuş, onay istemeyen istekleri uygula. Uygulananların açıklamaları. */
    fun applyDue(ctx: Context): List<String> {
        observeAll(ctx)
        val now = DelayClock.now(ctx)
        val due = list(ctx).filter { it.isDue(now) && !it.needsConfirm }
        return due.mapNotNull { if (apply(ctx, it)) it.label else null }
    }

    /** Onay isteyen, süresi dolmuş isteği uygula. */
    fun confirm(ctx: Context, id: String): Boolean {
        val p = list(ctx).firstOrNull { it.id == id } ?: return false
        if (!p.isDue(DelayClock.now(ctx))) return false
        return apply(ctx, p)
    }

    private fun apply(ctx: Context, p: Pending): Boolean {
        val h = synchronized(lock) { handlers[p.kind] }
        if (h == null) {
            cancel(ctx, p.id) // bu sürümde bilinmeyen tür: beklemede kalmasın
            return false
        }
        cancel(ctx, p.id)
        h(ctx, p.arg)
        EventLog.log(ctx, EventLog.INFO, ctx.packageName, null, "gecikmeli istek", p.kind, "uygulandı")
        return true
    }

    private fun save(ctx: Context, list: List<Pending>) {
        Prefs.of(ctx).edit().putString(KEY_PENDING, encode(list)).apply()
    }

    // ------------------------------------------------------------ biçim (test edilebilir)

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')

    internal fun encode(list: List<Pending>): String = list.joinToString("\n") {
        listOf(it.id, it.kind, clean(it.arg), clean(it.label), it.delayMs.toString(), it.progress.encode(),
            if (it.needsConfirm) "1" else "0").joinToString("\t")
    }

    internal fun decode(s: String?): List<Pending> {
        if (s.isNullOrEmpty()) return emptyList()
        return s.split('\n').mapNotNull { line ->
            val f = line.split('\t')
            if (f.size != 7) return@mapNotNull null
            Pending(f[0], f[1], f[2], f[3], f[4].toLongOrNull() ?: return@mapNotNull null,
                Progress.decode(f[5]) ?: return@mapNotNull null, f[6] == "1")
        }
    }

    /** "24 saat", "1 sa 30 dk", "12 dk". */
    @JvmStatic
    fun formatHours(ms: Long): String {
        val min = (ms + 59_999) / 60_000
        val h = min / 60
        val m = min % 60
        return when {
            h > 0 && m == 0L -> "$h saat"
            h > 0 -> "$h sa $m dk"
            else -> "$m dk"
        }
    }
}
