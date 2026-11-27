package com.volkan.c2mblocker

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Tanılama için olay günlüğü: koruma, site engeli, C2 katmanı ve yönlendirmeler ne zaman ve
 * hangi ekranda tetiklendi. Yalnızca cihazda, uygulama klasöründe tutulur; hiçbir yere
 * kendiliğinden gönderilmez. Kullanıcı isterse panelden paylaşır.
 *
 * Yazma işi arka plan iş parçacığında yapılır: servis ana iş parçacığında olay işlerken
 * dosya erişimi beklemesin.
 */
object EventLog {
    const val MAX = 300
    const val SNIPPET = 40
    private const val DIR = "logs"
    private const val FILE = "events.tsv"
    private const val SEEN_FILE = "seen_classes.txt"
    private const val MAX_SEEN = 250

    /** Kayıt türleri. */
    const val GUARD = "GUARD"
    const val SITE = "SITE"
    const val C2_COVER = "C2_COVER"
    const val REDIRECT = "REDIRECT"
    const val HEAL = "HEAL"
    /** Pencere değişimi (TYPE_WINDOW_STATE_CHANGED): paket ve sınıf adı. */
    const val WINDOW = "WINDOW"
    /** Ana ekranda bir simgeye dokunuldu (TYPE_VIEW_CLICKED). */
    const val TAP = "TAP"
    /** Servisin taraması uzun sürdü ya da çok sık yapıldı. */
    const val SLOW = "SLOW"
    const val INFO = "INFO"

    data class Entry(
        val at: Long,
        val type: String,
        val pkg: String,
        val cls: String,
        val rule: String,
        val snippet: String,
        val action: String,
    )

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "vocd-log").apply { isDaemon = true } }
    @Volatile private var ring: RingFile? = null
    @Volatile private var seen: RingFile? = null
    private val seenSet = HashSet<String>()
    private var lastWindowKey: String? = null

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }

    private fun ring(ctx: Context): RingFile =
        ring ?: synchronized(this) { ring ?: RingFile(File(dir(ctx), FILE), MAX).also { ring = it } }

    private fun seenRing(ctx: Context): RingFile =
        seen ?: synchronized(this) {
            seen ?: RingFile(File(dir(ctx), SEEN_FILE), MAX_SEEN).also {
                seen = it
                seenSet.addAll(it.lines())
            }
        }

    fun log(
        ctx: Context,
        type: String,
        pkg: CharSequence? = null,
        cls: CharSequence? = null,
        rule: String = "",
        snippet: CharSequence? = null,
        action: String = "",
    ) {
        val line = format(Entry(System.currentTimeMillis(), type, str(pkg), str(cls), rule, str(snippet), action))
        val app = ctx.applicationContext
        io.execute { runCatching { ring(app).append(line) } }
    }

    /**
     * Pencere değişimi: arka arkaya aynı paket / sınıf tekrar yazılmaz. Görülen her farklı
     * paket / sınıf ikilisi ayrıca kalıcı bir listeye girer (ayar ekranlarını sınıf adıyla
     * tanımak için cihazın gerçek ad listesi).
     */
    fun window(ctx: Context, pkg: String, cls: CharSequence?) {
        val key = pkg + "/" + str(cls)
        synchronized(this) {
            if (key == lastWindowKey) return
            lastWindowKey = key
        }
        log(ctx, WINDOW, pkg, cls)
        val app = ctx.applicationContext
        io.execute {
            runCatching {
                val r = seenRing(app)
                synchronized(this) {
                    if (!seenSet.add(key)) return@runCatching
                }
                r.append(key)
            }
        }
    }

    /** Kayıt sayısı; dosya her seferinde yeniden ayrıştırılmaz (ilk çağrı sayar). Arka planda çağır. */
    fun count(ctx: Context): Int = ring(ctx).size()

    /** En yeni en üstte. Dosya okur: arka plan iş parçacığında çağır. */
    fun entries(ctx: Context): List<Entry> =
        ring(ctx).lines().mapNotNull { parse(it) }.asReversed()

    fun seenClasses(ctx: Context): List<String> = seenRing(ctx).lines().sorted()

    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        io.submit {
            ring(app).clear()
            seenRing(app).clear()
            synchronized(this) {
                seenSet.clear()
                lastWindowKey = null
            }
        }.get()
    }

    /** Paylaşılacak metin dosyası: cihaz bilgisi, görülen ekran sınıfları ve olaylar. */
    fun exportFile(ctx: Context, appName: String, versionName: String): File {
        val out = File(dir(ctx), "${appName.lowercase(Locale.ROOT)}-gunluk.txt")
        val sb = StringBuilder()
        sb.append(appName).append(' ').append(versionName).append(" olay günlüğü\n")
        sb.append("Oluşturma: ").append(stamp(System.currentTimeMillis())).append('\n')
        sb.append("Cihaz: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
            .append(") · ").append(Build.DISPLAY).append("\n\n")
        sb.append("== Görülen ekranlar (paket/sınıf) ==\n")
        seenClasses(ctx).forEach { sb.append(it).append('\n') }
        sb.append("\n== Olaylar (en yeni üstte) ==\n")
        entries(ctx).forEach { sb.append(display(it)).append('\n') }
        out.writeText(sb.toString())
        return out
    }

    // ------------------------------------------------------------ biçim (test edilebilir)

    internal fun str(cs: CharSequence?): String = cs?.toString() ?: ""

    /** "Merhaba" → "M…(7)": yalnızca ilk harf ve uzunluk. Boş metin boş kalır. */
    fun mask(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return ""
        return t.substring(0, t.offsetByCodePoints(0, 1)) + "…(" + t.codePointCount(0, t.length) + ")"
    }

    /**
     * Günlükte site adı açık yazılmaz (günlük bir hatırlatıcıya dönüşmesin): "ornek.com" →
     * "o…(5).com". Hangi kaydın hangi siteye ait olduğu yine ayırt edilebilir.
     */
    fun maskHost(host: String): String {
        val dot = host.lastIndexOf('.')
        if (dot <= 0) return mask(host)
        return mask(host.substring(0, dot)) + host.substring(dot)
    }

    fun clean(s: String, max: Int = 200): String {
        val one = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
        return if (one.length > max) one.substring(0, max) + "…" else one
    }

    internal fun format(e: Entry): String = listOf(
        e.at.toString(), clean(e.type, 16), clean(e.pkg, 80), clean(e.cls, 120),
        clean(e.rule, 80), clean(e.snippet, SNIPPET), clean(e.action, 80),
    ).joinToString("\t")

    internal fun parse(line: String): Entry? {
        val f = line.split('\t')
        if (f.size < 7) return null
        val at = f[0].toLongOrNull() ?: return null
        return Entry(at, f[1], f[2], f[3], f[4], f[5], f[6])
    }

    private fun stamp(at: Long): String =
        SimpleDateFormat("dd.MM HH:mm:ss.SSS", Locale.ROOT).format(Date(at))

    /** "21.11 22:43:05.120 GUARD com.android.settings / X · kural · "metin" → eylem" */
    fun display(e: Entry): String = buildString {
        append(stamp(e.at)).append(' ').append(e.type)
        if (e.pkg.isNotEmpty()) append(' ').append(e.pkg)
        if (e.cls.isNotEmpty()) append(" / ").append(e.cls)
        if (e.rule.isNotEmpty()) append(" · ").append(e.rule)
        if (e.snippet.isNotEmpty()) append(" · \"").append(e.snippet).append('"')
        if (e.action.isNotEmpty()) append(" → ").append(e.action)
    }
}

/**
 * En fazla [max] satır tutan dosya. Satırlar sona eklenir; dosya 2×max satırı geçince son
 * max satırla yeniden yazılır. Okuma her zaman son max satırı döndürür.
 */
internal class RingFile(private val file: File, private val max: Int) {
    private var count = -1

    private fun ensureCount() {
        if (count < 0) count = if (file.exists()) file.useLines { lines -> lines.count { it.isNotEmpty() } } else 0
    }

    /** Okunabilecek satır sayısı (en fazla max); sayaçtan okunur. */
    @Synchronized
    fun size(): Int {
        ensureCount()
        return minOf(count, max)
    }

    @Synchronized
    fun append(line: String) {
        ensureCount()
        file.appendText(line + "\n")
        count++
        if (count >= max * 2) {
            val keep = lines()
            file.writeText(keep.joinToString("\n", postfix = if (keep.isEmpty()) "" else "\n"))
            count = keep.size
        }
    }

    @Synchronized
    fun lines(): List<String> {
        if (!file.exists()) return emptyList()
        val all = file.readLines().filter { it.isNotEmpty() }
        return if (all.size > max) all.subList(all.size - max, all.size) else all
    }

    @Synchronized
    fun clear() {
        file.delete()
        count = 0
    }
}
