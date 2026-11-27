package com.volkan.core

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** Bir an: duvar saati, açılıştan beri geçen süre ve açılış sayacı. */
data class ClockNow(val wall: Long, val elapsed: Long, val boot: Int)

/**
 * Cihaz saatinden ve yeniden başlatmadan etkilenmeyen süre sayacı (B8). Gecikmeli istekler,
 * geçici korumasızlık ve yanlış şifre beklemesi bununla ölçülür (B3).
 *
 * - Aynı açılış içinde geçen süre elapsedRealtime farkıdır; duvar saatini değiştirmek etkilemez.
 * - Yeniden başlatma olduysa (açılış sayacı değişti ya da elapsedRealtime geriledi), önceki
 *   açılışta son görülene kadar biriken süre korunur ve yeni açılıştan beri geçen süre eklenir.
 *   Telefonun kapalı kaldığı süre sayılmaz (sayaç yalnızca yavaşlar, hızlanmaz).
 * - Yeniden başlatmada duvar saati son görülenden gerideyse süre baştan başlar.
 *
 * [observe] saf bir fonksiyondur; kalıcı hale getirmek için sonucu saklamak yeterli.
 */
data class Progress(val boot: Int, val elapsedAtObs: Long, val accumulated: Long, val lastWall: Long) {

    fun observe(now: ClockNow): Progress {
        val rebooted = now.boot != boot || now.elapsed < elapsedAtObs
        val acc = if (!rebooted) {
            accumulated + (now.elapsed - elapsedAtObs)
        } else if (now.wall + WALL_TOLERANCE_MS < lastWall) {
            0L // saat geri alınıp yeniden başlatıldı: baştan
        } else {
            accumulated + now.elapsed
        }
        return Progress(now.boot, now.elapsed, acc, now.wall)
    }

    fun encode(): String = "$boot,$elapsedAtObs,$accumulated,$lastWall"

    companion object {
        /** Ağdan saat düzeltmesi gibi küçük geri gidişler sayılmaz. */
        const val WALL_TOLERANCE_MS = 5 * 60_000L

        fun start(now: ClockNow) = Progress(now.boot, now.elapsed, 0L, now.wall)

        fun decode(s: String?): Progress? {
            val f = s?.split(',') ?: return null
            if (f.size != 4) return null
            return Progress(
                f[0].toIntOrNull() ?: return null,
                f[1].toLongOrNull() ?: return null,
                f[2].toLongOrNull() ?: return null,
                f[3].toLongOrNull() ?: return null,
            )
        }
    }
}

object DelayClock {
    @Volatile
    private var bootCount: Int? = null

    /** Açılış sayacı süreç boyunca değişmez (yeniden başlatma süreci de öldürür). */
    private fun boot(ctx: Context): Int = bootCount ?: try {
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)
    } catch (e: RuntimeException) {
        -1
    }.also { bootCount = it }

    @JvmStatic
    fun now(ctx: Context) = ClockNow(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot(ctx))
}
