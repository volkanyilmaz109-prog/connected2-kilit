package com.volkan.c2mblocker.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.volkan.c2mblocker.SiteBlocklist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Site listesi işleri (içe aktarma). Ekranın yaşamından bağımsız, süreç boyunca yaşayan bir
 * kapsamda çalışır: ekran dönse, dosya seçiciden dönülse ya da panel kilitlense de iş yarıda
 * kalmaz. Sonuç [result]'a yazılır ve panel açıkken gösterilir.
 */
internal object SiteJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Süren işin açıklaması; iş yoksa null. */
    var busy by mutableStateOf<String?>(null)
        private set

    /** Gösterilmeyi bekleyen sonuç mesajı. */
    var result by mutableStateOf<String?>(null)

    /** Liste her değiştiğinde artar; ekranlar listeyi yeniden okusun. */
    var generation by mutableIntStateOf(0)
        private set

    /** Metni arka planda ayrıştırıp listeye ekler; [load] dosya / ağ okuması yapabilir. */
    fun import(ctx: Context, label: String, single: Boolean = false, load: () -> String) {
        if (busy != null) return
        val app = ctx.applicationContext
        busy = label
        scope.launch {
            val message = try {
                val (found, added) = withContext(Dispatchers.IO) {
                    val raw = load()
                    val parsed = if (single) SiteBlocklist.parseSingle(raw) else SiteBlocklist.parse(raw)
                    parsed.size to SiteBlocklist.add(app, parsed)
                }
                if (found == 0) "Listede geçerli site bulunamadı"
                else "%,d site okundu, %,d yeni site eklendi".format(found, added)
            } catch (e: Exception) {
                "Yüklenemedi: ${e.message ?: e.javaClass.simpleName}"
            }
            busy = null
            generation++
            result = message
        }
    }

    /**
     * Tek siteyi siler / listeyi temizler. 77 binlik listede dosyanın tamamı yeniden yazıldığı
     * için arka planda çalışır; arayüz takılmaz.
     */
    fun remove(ctx: Context, domain: String) = edit(ctx, "Silinemedi") { SiteBlocklist.remove(it, domain) }

    fun clear(ctx: Context) = edit(ctx, "Liste temizlenemedi") { SiteBlocklist.clear(it) }

    private fun edit(ctx: Context, failure: String, block: (Context) -> Unit) {
        val app = ctx.applicationContext
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block(app) }
            } catch (e: Exception) {
                result = "$failure: ${e.message ?: e.javaClass.simpleName}"
            }
            generation++
        }
    }

    fun takeResult(): String? = result.also { result = null }
}
