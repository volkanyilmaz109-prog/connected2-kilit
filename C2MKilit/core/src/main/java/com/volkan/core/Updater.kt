package com.volkan.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * GitHub Releases üzerinden güncelleme. İki uygulama aynı depodan yayınlanır: VOCD "v5.0",
 * VOC2 "voc2-v1.0" gibi etiketlerle. Her uygulama yalnızca kendi önekine ve kendi APK adına
 * bakar ([AppConfig.releaseTagPrefix], [AppConfig.apkPrefix]). Yüklü sürümden yeni bir sürüm
 * varsa APK indirilir, aynı paket ve aynı imza olduğu doğrulanır, sonra Android'in kendi
 * kurulum ekranı açılır. Kurulumu kullanıcı onaylar; uygulama sessizce kurulum yapamaz.
 */
object Updater {
    const val REPO = "volkanyilmaz109-prog/connected2-kilit"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"
    /** "latest" yerine liste: VOC2 sürümleri "latest" işaretlenmez, VOCD'ninkiler önekle ayrılır. */
    private const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases?per_page=40"
    private const val AUTHORITY_SUFFIX = ".updates"

    data class Release(val tag: String, val notes: String, val apkUrl: String, val apkSize: Long)

    /** /releases listesindeki bir kayıt (JSON'dan ayrılmış hali, test edilebilir). */
    data class Listed(
        val tag: String,
        val draft: Boolean,
        val prerelease: Boolean,
        val notes: String,
        val assets: List<Asset>,
    )

    data class Asset(val name: String, val url: String, val size: Long)

    /**
     * Etiket bu uygulamanın mı: önekten hemen sonra rakam gelmeli. VOCD'nin öneki "v" olduğu
     * için "voc2-v1.0" (v'den sonra "o") VOCD sayılmaz.
     */
    internal fun versionOfTag(tag: String, prefix: String): String? {
        if (!tag.startsWith(prefix)) return null
        val rest = tag.substring(prefix.length)
        return if (rest.firstOrNull()?.isDigit() == true) rest else null
    }

    /**
     * Listeden bu uygulamanın en yeni yayınlanmış sürümü: taslak ve ön sürüm işaretliler
     * atlanır, etiket öneki ve APK adı ([apkName]) birebir tutmalı.
     */
    internal fun pick(list: List<Listed>, tagPrefix: String, apkPrefix: String): Release? {
        var best: Release? = null
        var bestVersion: String? = null
        for (r in list) {
            if (r.draft || r.prerelease) continue
            val version = versionOfTag(r.tag, tagPrefix) ?: continue
            val apk = r.assets.firstOrNull { it.name.equals(apkName(apkPrefix, version), ignoreCase = true) } ?: continue
            if (bestVersion == null || isNewer(version, bestVersion)) {
                best = Release(r.tag, r.notes, apk.url, apk.size)
                bestVersion = version
            }
        }
        return best
    }

    /** Sürümdeki APK'nın adı: "VOCD-" + "5.0" → "VOCD-v5.0.apk", "VOC2-" + "1.0" → "VOC2-v1.0.apk". */
    internal fun apkName(apkPrefix: String, version: String) = "${apkPrefix}v$version.apk"

    /** Bulunan sürüm yüklü olandan yeni mi (etiketin öneki atılarak karşılaştırılır). */
    fun isNewerRelease(release: Release, installed: String): Boolean {
        val v = versionOfTag(release.tag, Core.config.releaseTagPrefix) ?: return false
        return isNewer(v, installed)
    }

    /** "v3.2.1" → [3, 2, 1]. Sayıyla başlamayan ilk parçada durur ("3.2-beta" → [3, 2]). */
    internal fun versionParts(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '_', '+')
            .map { part -> part.takeWhile { it.isDigit() } }
            .takeWhile { it.isNotEmpty() }
            .map { it.toInt() }

    /**
     * Sayısal kısımdan sonraki ön sürüm eki: "5.0-faz0" → "faz0", "v3.2" → "". Semver'deki
     * "+derleme" bilgisi karşılaştırmaya girmez.
     */
    internal fun preRelease(v: String): String {
        val s = v.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        var i = 0
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
        return s.substring(i).trimStart('-', '_', '.').lowercase()
    }

    /**
     * Semver gibi: önce sayılar; sayılar aynıysa eki olan sürüm eksizden eskidir
     * ("5.0-faz0" < "5.0"), iki ek de varsa doğal sırayla karşılaştırılır ("faz9" < "faz10").
     */
    internal fun isNewer(tag: String, current: String): Boolean {
        val a = versionParts(tag)
        val b = versionParts(current)
        if (a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        val pa = preRelease(tag)
        val pb = preRelease(current)
        return when {
            pa.isEmpty() -> pb.isNotEmpty()
            pb.isEmpty() -> false
            else -> naturalCompare(pa, pb) > 0
        }
    }

    /** Rakam dizileri sayı olarak, geri kalanı metin olarak karşılaştırılır. */
    internal fun naturalCompare(a: String, b: String): Int {
        val ra = Regex("\\d+|\\D+").findAll(a).map { it.value }.toList()
        val rb = Regex("\\d+|\\D+").findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ra.size, rb.size)) {
            val x = ra[i]
            val y = rb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                x.trimStart('0').length.compareTo(y.trimStart('0').length)
                    .takeIf { it != 0 } ?: x.trimStart('0').compareTo(y.trimStart('0'))
            } else {
                x.compareTo(y)
            }
            if (c != 0) return c
        }
        return ra.size.compareTo(rb.size)
    }

    /** Arka plan thread'inde çağır. Bu uygulamaya ait yayınlanmış sürüm yoksa null. */
    fun fetchLatest(ctx: Context): Release? {
        val conn = URL(RELEASES_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", userAgent(ctx))
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode !in 200..299) error("GitHub ${conn.responseCode} döndürdü")
            val json = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val list = (0 until json.length()).map { i ->
                val o = json.getJSONObject(i)
                val assets = o.optJSONArray("assets")
                Listed(
                    tag = o.optString("tag_name"),
                    draft = o.optBoolean("draft"),
                    prerelease = o.optBoolean("prerelease"),
                    notes = o.optString("body").trim(),
                    assets = (0 until (assets?.length() ?: 0)).map { k ->
                        val a = assets!!.getJSONObject(k)
                        Asset(a.optString("name"), a.optString("browser_download_url"), a.optLong("size"))
                    },
                )
            }
            return pick(list, Core.config.releaseTagPrefix, Core.config.apkPrefix)
        } finally {
            conn.disconnect()
        }
    }

    private fun appName(ctx: Context) = ctx.getString(R.string.app_name)

    private fun userAgent(ctx: Context) = appName(ctx).filter { it.isLetterOrDigit() } + "-Android"

    /** Arka plan thread'inde çağır. onProgress 0..1 arası değer alır. */
    fun download(ctx: Context, release: Release, onProgress: (Float) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // eski indirmeleri temizle
        val target = File(dir, "${Core.config.apkPrefix}${release.tag.filter { it.isLetterOrDigit() || it == '.' }}.apk")
        val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", userAgent(ctx))
        try {
            if (conn.responseCode !in 200..299) error("İndirme başarısız (${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return target
    }

    /** Sorun yoksa null, varsa kullanıcıya gösterilecek açıklama. */
    fun verify(ctx: Context, file: File): String? {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }
        val apk = pm.getPackageArchiveInfo(file.path, flags) ?: return "İndirilen dosya geçerli bir APK değil"
        if (apk.packageName != ctx.packageName) return "İndirilen dosya ${appName(ctx)} değil"
        val mine = pm.getPackageInfo(ctx.packageName, flags)
        val apkSigners = signers(apk)
        // Bazı sürümler arşivin imzasını okuyamıyor; o durumda kontrolü Android'in kurulum
        // aşamasına bırakıyoruz (farklı imzalı APK eski sürümün üstüne zaten kurulmaz).
        if (apkSigners.isNotEmpty() && apkSigners != signers(mine)) return "İmza eşleşmiyor, kurulmadı"
        if (versionCode(apk) <= versionCode(mine)) return "İndirilen sürüm yüklü olandan yeni değil"
        return null
    }

    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun install(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + AUTHORITY_SUFFIX, file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        Sys.markLeaving(LockPolicy.Reason.Install)
        // Sıkı mod serbest bırakılmaz; yalnızca kurulum aracı kuralı, kurulum aracından çıkılana
        // (ya da 3 dk) kadar beklemede. Uygulama bilgisi ve diğer korunan ekranlar korunmaya devam eder.
        GuardEngine.pauseInstallerForUpdate()
        ctx.startActivity(intent)
    }

    private fun signers(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION") info.signatures
        }
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().map { sig -> md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
}
