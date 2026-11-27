package com.volkan.c2mblocker

import android.content.Context
import android.net.Uri
import androidx.core.util.AtomicFile
import com.volkan.core.Prefs
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Engelli site listesi. On binlerce alan adı olabileceği için SharedPreferences yerine
 * uygulama klasöründe düz metin dosyası olarak tutulur ve bellekte HashSet olarak önbelleğe alınır.
 * Servis ve arayüz aynı süreçte çalıştığı için önbellek ikisi arasında ortak.
 */
object SiteBlocklist {
    private const val FILE_NAME = "blocked_sites.txt"
    private const val KEY_BLOCK_COUNT = "site_block_count"
    private const val MAX_IMPORT_BYTES = 32L * 1024 * 1024

    /** Hosts dosyalarında site olmayan, atlanması gereken girişler. */
    private val SKIP = setOf(
        "localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost",
        "ip6-loopback", "ip6-localnet", "ip6-mcastprefix", "ip6-allnodes", "ip6-allrouters",
        "ip6-allhosts", "0.0.0.0",
    )

    data class Preset(val title: String, val detail: String, val url: String)

    val PRESETS = listOf(
        Preset(
            "Yetişkin içerik",
            "StevenBlack · yaklaşık 77 bin site",
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts",
        ),
        Preset(
            "Kumar ve bahis",
            "StevenBlack · kumar listesi",
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/gambling-only/hosts",
        ),
    )

    @Volatile
    private var cache: Set<String>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    private fun prefs(ctx: Context) = Prefs.of(ctx)

    /** Liste belleğe yüklendiyse tamamı; yüklenmediyse dosyayı okur (arka planda çağır). */
    fun all(ctx: Context): Set<String> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val loaded = readList(file(ctx))
            cache = loaded
            return loaded
        }
    }

    /** Liste belleğe yüklendi mi. */
    @JvmStatic
    fun isLoaded(): Boolean = cache != null

    /** Yüklendiyse site sayısı, yoksa null. Dosya okumaz. */
    fun cachedSize(): Int? = cache?.size

    /**
     * Listeyi arka planda belleğe yükler; bitince [onLoaded] (arka plan iş parçacığında) çağrılır.
     * Servis başlarken ve uygulama açılırken: ilk tarayıcı olayında ya da ilk ekranda 77 bin
     * satır ana iş parçacığında okunmasın.
     */
    @JvmStatic
    @JvmOverloads
    fun preload(ctx: Context, onLoaded: Runnable? = null) {
        if (cache != null) {
            onLoaded?.run()
            return
        }
        val app = ctx.applicationContext
        Thread({
            runCatching { all(app) }
            onLoaded?.run()
        }, "vocd-sites").apply { isDaemon = true }.start()
    }

    fun sorted(ctx: Context): List<String> = all(ctx).sorted()

    /** Listeye ekler, gerçekten yeni olan site sayısını döndürür. Arka planda çağır. */
    fun add(ctx: Context, domains: Collection<String>): Int = synchronized(this) {
        val set = HashSet(all(ctx))
        val before = set.size
        set.addAll(domains)
        if (set.size != before) save(ctx, set)
        set.size - before
    }

    /** Arka planda çağır: tüm dosyayı yeniden yazar. */
    fun remove(ctx: Context, domain: String) = synchronized(this) {
        val set = HashSet(all(ctx))
        if (set.remove(domain)) save(ctx, set)
    }

    /** Arka planda çağır. */
    fun clear(ctx: Context) = synchronized(this) { save(ctx, emptySet()) }

    /** Yazma başarısız olursa dosya da önbellek de eski listede kalır (hata yukarı iletilir). */
    private fun save(ctx: Context, set: Set<String>) {
        writeList(file(ctx), set.asSequence())
        cache = HashSet(set)
    }

    /**
     * Listeyi atomik yazar: önce yanındaki geçici dosyaya, bitince tek adımda yerine.
     * Yazma yarıda kalırsa (disk dolu, süreç öldü) eski dosya olduğu gibi kalır.
     */
    internal fun writeList(target: File, items: Sequence<String>) {
        val af = AtomicFile(target)
        val out = af.startWrite()
        try {
            val w = BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8))
            items.forEach { w.write(it); w.write('\n'.code) }
            w.flush() // akışı kapatma: finishWrite diske eşitleyip kendisi kapatır
            af.finishWrite(out)
        } catch (e: Throwable) {
            af.failWrite(out)
            throw e
        }
    }

    internal fun readList(target: File): Set<String> {
        val af = AtomicFile(target)
        if (!target.exists() && !File(target.path + ".bak").exists()) return emptySet()
        return af.openRead().bufferedReader().useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() }.toHashSet()
        }
    }

    @JvmStatic
    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(BlockerService.KEY_SITES_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(BlockerService.KEY_SITES_ON, on).apply()
    }

    @JvmStatic
    fun countBlock(ctx: Context) {
        val p = prefs(ctx)
        p.edit().putInt(KEY_BLOCK_COUNT, p.getInt(KEY_BLOCK_COUNT, 0) + 1).apply()
    }

    fun blockCount(ctx: Context): Int = prefs(ctx).getInt(KEY_BLOCK_COUNT, 0)

    /**
     * Alan adı ya da üst alan adlarından biri listedeyse eşleşen girişi döndürür:
     * "m.ornek.com" için "m.ornek.com" ve "ornek.com" denenir, tek başına "com" denenmez.
     */
    @JvmStatic
    fun match(ctx: Context, host: String): String? = matchIn(all(ctx), host)

    /**
     * Servis için: liste henüz yüklenmediyse dosya okumadan null döner ve yüklemeyi başlatır
     * (servisin ana iş parçacığı beklemesin; yükleme bitince servis yeniden tarar).
     */
    @JvmStatic
    fun matchIfLoaded(ctx: Context, host: String): String? {
        val set = cache
        if (set == null) {
            preload(ctx)
            return null
        }
        return matchIn(set, host)
    }

    internal fun matchIn(set: Set<String>, host: String): String? {
        // Test adresi her zaman engelli: engelin çalıştığını görmek için gerçek bir site açmaya gerek yok.
        if (host == TEST_HOST || host.endsWith(".$TEST_HOST")) return TEST_HOST
        if (set.isEmpty()) return null
        var h = host
        while (h.contains('.')) {
            if (h in set) return h
            h = h.substringAfter('.')
        }
        // Noktasız girişler anahtar kelime: adresin herhangi bir yerinde geçerse engellenir
        // ("instagram" → instagram.com, m.instagram.com, instagram-com.translate.goog ...).
        return keywordsOf(set).firstOrNull { host.contains(it) }
    }

    /** En kısa anahtar kelime; daha kısası çok fazla siteyi yanlışlıkla kapatır. */
    const val MIN_KEYWORD = 4

    /** "Engeli test et" düğmesinin açtığı, her zaman engelli zararsız adres. */
    const val TEST_HOST = "vocd-test.example.org"
    const val TEST_URL = "https://$TEST_HOST/"

    /**
     * Adres çubuğu metni: önce alan adı ([matchIn]), sonra anahtar kelimeler adresin geri
     * kalanında (yol ve sorgu dahil, ör. google.com/search?q=…, reddit.com/r/…). Yol ve sorguda
     * anahtar kelime bir sözcüğün başında olmalı ("porn" → "/porno", "q=porn+x" evet; "spornet" hayır).
     */
    @JvmStatic
    fun matchUrlIfLoaded(ctx: Context, text: String): String? {
        val set = cache
        if (set == null) {
            preload(ctx)
            return null
        }
        return matchUrl(set, text)
    }

    internal fun matchUrl(set: Set<String>, text: String): String? {
        val host = hostOf(text) ?: return null
        matchIn(set, host)?.let { return it }
        val rest = decode(text.trim().lowercase().substringAfter("://").substringAfter('/', ""))
        if (rest.isEmpty()) return null
        return keywordsOf(set).firstOrNull { containsWordStart(rest, it) }
    }

    /** Arama kutusu / sonuç sayfası metni: anahtar kelimelerden biri bir sözcüğün başında geçiyor mu. */
    @JvmStatic
    fun matchTextIfLoaded(text: CharSequence?): String? {
        val set = cache ?: return null
        if (text.isNullOrEmpty()) return null
        val t = text.toString().lowercase()
        return keywordsOf(set).firstOrNull { containsWordStart(t, it) }
    }

    /** Taranacak anahtar kelimeler (arama sayfalarında tek tek sorgulanır; en fazla [limit]). */
    @JvmStatic
    fun keywordsIfLoaded(limit: Int): List<String> = cache?.let { keywordsOf(it).take(limit) }.orEmpty()

    internal fun containsWordStart(text: String, word: String): Boolean {
        var i = text.indexOf(word)
        while (i >= 0) {
            if (i == 0 || !text[i - 1].isLetterOrDigit()) return true
            i = text.indexOf(word, i + 1)
        }
        return false
    }

    private fun decode(s: String): String = try {
        java.net.URLDecoder.decode(s.replace("+", " "), "UTF-8")
    } catch (e: IllegalArgumentException) {
        s
    }

    /** Arama motoru sonuç sayfası mı (sorgu metni sayfada da denetlenir). */
    @JvmStatic
    fun isSearchHost(host: String?): Boolean {
        if (host == null) return false
        return host.startsWith("google.") || host.contains(".google.") || host == "bing.com" ||
            host.endsWith(".bing.com") || host.startsWith("yandex.") || host.contains(".yandex.") ||
            host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") || host.endsWith("search.yahoo.com")
    }

    /** Kullanıcı onayıyla eklenebilecek küçük varsayılan anahtar kelime listesi. */
    val SUGGESTED_KEYWORDS = listOf(
        "porn", "porno", "hentai", "nsfw", "onlyfans", "xvideo", "xhamster", "erotik", "nude",
    )

    private const val KEY_SHOW_COUNTERS = "show_counters"

    /** Sayaçlar varsayılan gizli: kontrol hedefi olmasın. */
    fun showCounters(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_COUNTERS, false)

    fun setShowCounters(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_SHOW_COUNTERS, on).apply()
    }

    @Volatile
    private var keywordCache: Pair<Set<String>, List<String>>? = null

    private fun keywordsOf(set: Set<String>): List<String> {
        keywordCache?.let { if (it.first === set) return it.second }
        val k = set.filter { '.' !in it }
        keywordCache = set to k
        return k
    }

    /**
     * Elle tek giriş: alan adı ya da URL ise alan adı, nokta içermeyen tek bir sözcükse
     * (ör. "instagram") anahtar kelime olarak eklenir.
     */
    fun parseSingle(text: String): List<String> {
        val parsed = parse(text)
        if (parsed.isNotEmpty()) return parsed
        val word = text.trim().lowercase().removePrefix("www.")
        val ok = word.length >= MIN_KEYWORD && word !in SKIP &&
            word.all { it.isLetterOrDigit() || it == '-' }
        return if (ok) listOf(word) else emptyList()
    }

    /**
     * Elle tek girişte, giriş neden eklenemedi? Eklenebiliyorsa ya da özel bir neden yoksa null.
     * "abc" gibi kısa bir kelimede genel "geçerli site yok" yerine bunu söyle.
     */
    fun singleProblem(text: String): String? {
        if (parseSingle(text).isNotEmpty()) return null
        val word = text.trim().lowercase().removePrefix("www.")
        val looksLikeWord = word.isNotEmpty() && word.all { it.isLetterOrDigit() || it == '-' }
        return if (looksLikeWord && word.length < MIN_KEYWORD) "Kelime en az $MIN_KEYWORD harf olmalı" else null
    }

    /** Adres çubuğu metninden ya da bir URL'den alan adını çıkarır; site değilse null. */
    @JvmStatic
    fun hostOf(text: String): String? {
        // Adres çubukları yön işaretleri gibi görünmez karakterler ekleyebiliyor; onları at.
        var s = text.filterNot { Character.getType(it) == Character.FORMAT.toInt() || it == '\u00A0' }
            .trim().lowercase()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        s = s.substringAfter("://")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfter('@')
            .substringBefore(':')
            .trimEnd('.')
            .removePrefix("www.")
        val valid = s.contains('.') && !s.startsWith('.') && !s.contains("..") &&
            s.all { it.isLetterOrDigit() || it == '.' || it == '-' }
        return if (valid && s !in SKIP) s else null
    }

    /**
     * Toplu listeyi ayrıştırır. Desteklenen biçimler:
     * - her satırda bir alan adı veya URL (virgül / boşlukla ayrılmış da olabilir)
     * - hosts dosyası: "0.0.0.0 ornek.com"
     * - adblock: "||ornek.com^"
     * "#" sonrası ve "!" ile başlayan satırlar yorum sayılır.
     */
    fun parse(text: String): List<String> = parseLines(text.lineSequence())

    /** [parse]'ın satır satır sürümü: dosyanın tamamı belleğe alınmadan ayrıştırılır. */
    fun parseLines(lines: Sequence<String>): List<String> {
        val out = LinkedHashSet<String>()
        lines.forEach { raw ->
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return@forEach
            line = line.substringBefore('#').trim()
            if (line.startsWith("||")) line = line.removePrefix("||").substringBefore('^')
            val tokens = line.split(' ', '\t', ',', ';').filter { it.isNotBlank() }
            val rest = if (tokens.isNotEmpty() && looksLikeIp(tokens[0])) tokens.drop(1) else tokens
            rest.forEach { token -> hostOf(token)?.let(out::add) }
        }
        return out.toList()
    }

    private fun looksLikeIp(s: String): Boolean =
        s.all { it.isDigit() || it == '.' } && s.count { it == '.' } == 3 ||
            s.contains(':') && s.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' }

    /** Arka plan thread'inde çağır: dosyayı okuyup ayrıştırır. */
    fun readUri(ctx: Context, uri: Uri): List<String> {
        val input = ctx.contentResolver.openInputStream(uri) ?: error("Dosya açılamadı")
        return input.use { parseStream(it) }
    }

    /** Yalnızca https: liste yolda değiştirilemesin. */
    fun isAllowedUrl(url: String): Boolean = url.trim().startsWith("https://", ignoreCase = true)

    /** Arka plan thread'inde çağır: ağdan indirip ayrıştırır. */
    fun download(url: String): List<String> {
        require(isAllowedUrl(url)) { "Yalnızca https:// bağlantıları kabul edilir" }
        val conn = URL(url.trim()).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true // Android https'ten http'ye yönlendirmeyi izlemez
        try {
            if (conn.responseCode !in 200..299) error("Sunucu ${conn.responseCode} döndürdü")
            return conn.inputStream.use { parseStream(it) }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Akışı satır satır ayrıştırır; dosyanın tamamı (32 MB bayt + UTF-16 kopyası) bellekte
     * tutulmaz. [maxBytes] aşılırsa hata verir.
     */
    internal fun parseStream(input: InputStream, maxBytes: Long = MAX_IMPORT_BYTES): List<String> {
        val limited = LimitedInputStream(input, maxBytes)
        return BufferedReader(InputStreamReader(limited, Charsets.UTF_8)).useLines { parseLines(it) }
    }

    private class LimitedInputStream(input: InputStream, private val max: Long) : FilterInputStream(input) {
        private var total = 0L

        private fun count(n: Int): Int {
            if (n > 0) {
                total += n
                if (total > max) throw IOException("Dosya çok büyük (en fazla ${max / (1024 * 1024)} MB)")
            }
            return n
        }

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) count(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
    }
}
