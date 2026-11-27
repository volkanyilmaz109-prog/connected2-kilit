package com.volkan.voc2

import com.volkan.core.EventLog

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * C2 ekran kaydedici: C2 öndeyken tüm pencerelerinin düğüm ağacını (sınıf, viewId, sınırlar,
 * seçili / tıklanabilir, metin) bir dosyaya döker. İzinli ekranların imzasını çıkarmak için.
 *
 * Metinler varsayılan olarak maskelidir (yalnızca ilk harf ve uzunluk). "Açık metin" seçilse
 * bile sohbet balonları, yazma alanları ve ekranın ortasındaki uzun metinler maskeli kalır;
 * sohbet içeriği dosyaya girmez. Dosya yalnızca cihazda durur.
 */
object C2Recorder {
    /** Kaydedici açık mı: C2 öndeyken "Kaydet" düğmesi görünür. */
    @Volatile var armed = false
    /** Kısa arayüz metinleri (sekme, başlık, düğme) açık yazılsın mı. */
    @Volatile var plainText = false

    private const val FILE = "c2_ekranlar.txt"
    private const val MAX_NODES = 3000
    private const val MAX_DEPTH = 60
    private const val PLAIN_MAX = 30
    private const val HEADER = "=== EKRAN "

    /** Bu viewId'lerin altındaki her metin her durumda maskelenir (sohbet içeriği, yazma alanı). */
    private val PRIVATE_ID = Regex("message|msg|bubble|conversation|chat_?text|typing|input|reply|comment", RegexOption.IGNORE_CASE)

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "voc2-rec").apply { isDaemon = true } }

    fun file(ctx: Context): File = File(File(ctx.applicationContext.filesDir, "logs").apply { mkdirs() }, FILE)

    @Volatile private var saved = -1

    /** Kaydedilmiş ekran sayısı. */
    fun count(ctx: Context): Int {
        if (saved < 0) {
            val f = file(ctx)
            saved = if (!f.exists()) 0 else f.useLines { lines -> lines.count { it.startsWith(HEADER) } }
        }
        return saved
    }

    fun clear(ctx: Context) {
        io.submit { file(ctx).delete() }.get()
        saved = 0
    }

    // ------------------------------------------------------------ döküm

    /**
     * C2'nin pencerelerini döker. [windows] ile [roots] aynı sırada; pencere bilgisi
     * bilinmiyorsa null olabilir. Arayan iş parçacığında ağaç okunur, dosyaya arka planda yazılır.
     */
    fun dump(
        ctx: Context,
        pkg: String,
        windows: List<AccessibilityWindowInfo?>,
        roots: List<AccessibilityNodeInfo>,
        label: String,
        lastClass: String?,
    ) {
        val plain = plainText
        val n = count(ctx) + 1
        saved = n
        val sb = StringBuilder()
        sb.append(HEADER).append(n).append(" · ")
            .append(SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(Date()))
            .append(" · ").append(label).append('\n')
        sb.append("Paket: ").append(pkg).append(" · sürüm: ").append(versionOf(ctx, pkg))
            .append(" · son etkinlik: ").append(lastClass ?: "—")
            .append(" · metin: ").append(if (plain) "kısa arayüz metni açık" else "maskeli").append('\n')
        val screen = Point()
        (ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealSize(screen)
        sb.append("Ekran: ").append(screen.x).append('x').append(screen.y).append('\n')
        var nodes = 0
        for (i in roots.indices) {
            val wi = windows.getOrNull(i)
            val wr = Rect()
            if (wi != null) wi.getBoundsInScreen(wr) else roots[i].getBoundsInScreen(wr)
            sb.append("--- pencere ").append(i + 1)
            if (wi != null) {
                sb.append(" · tür=").append(windowType(wi.type)).append(" · katman=").append(wi.layer)
                    .append(" · etkin=").append(wi.isActive).append(" · odak=").append(wi.isFocused)
                if (Build.VERSION.SDK_INT >= 24) wi.title?.let { sb.append(" · başlık=\"").append(maskAlways(it.toString())).append('"') }
            }
            sb.append(" · sınırlar=").append(rect(wr)).append('\n')
            nodes += walk(roots[i], 0, wr, plain, false, sb, MAX_NODES - nodes)
        }
        sb.append("(").append(nodes).append(" düğüm)\n\n")
        val text = sb.toString()
        val f = file(ctx)
        io.execute { runCatching { f.appendText(text) } }
        EventLog.log(ctx, EventLog.INFO, pkg, lastClass, "ekran kaydı $n", label, "$nodes düğüm")
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        win: Rect,
        plain: Boolean,
        privateParent: Boolean,
        sb: StringBuilder,
        budget: Int,
    ): Int {
        if (budget <= 0) return 0
        val b = Rect()
        node.getBoundsInScreen(b)
        val id = node.viewIdResourceName
        val shortId = id?.substringAfter(":id/")
        val private = privateParent || node.isEditable || (shortId != null && PRIVATE_ID.containsMatchIn(shortId)) || node.isPassword
        val yRel = if (win.height() > 0) (b.centerY() - win.top).toFloat() / win.height() else 0.5f

        repeat(depth.coerceAtMost(40)) { sb.append(' ') }
        sb.append(node.className?.toString()?.substringAfterLast('.') ?: "?")
        if (shortId != null) sb.append(" #").append(shortId)
        sb.append(' ').append(rect(b))
        if (node.isSelected) sb.append(" sel")
        if (node.isClickable) sb.append(" clk")
        if (node.isLongClickable) sb.append(" lclk")
        if (node.isScrollable) sb.append(" scr")
        if (node.isCheckable) sb.append(if (node.isChecked) " chk+" else " chk")
        if (node.isFocused) sb.append(" foc")
        if (node.isEditable) sb.append(" ed")
        if (!node.isVisibleToUser) sb.append(" gizli")
        if (node.childCount > 0) sb.append(" c=").append(node.childCount)
        textField(sb, "t", node.text, plain, private, node.isClickable, node.isSelected, yRel)
        textField(sb, "d", node.contentDescription, plain, private, node.isClickable, node.isSelected, yRel)
        sb.append('\n')

        var used = 1
        if (depth >= MAX_DEPTH) return used
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            used += walk(c, depth + 1, win, plain, private, sb, budget - used)
            if (used >= budget) break
        }
        return used
    }

    private fun textField(
        sb: StringBuilder, key: String, value: CharSequence?, plain: Boolean, private: Boolean,
        clickable: Boolean, selected: Boolean, yRel: Float,
    ) {
        if (value == null || value.isEmpty()) return
        val s = value.toString()
        sb.append(' ').append(key).append("=\"")
            .append(if (showPlain(s, plain, private, clickable, selected, yRel)) EventLog.clean(s) else mask(s))
            .append('"')
    }

    // ------------------------------------------------------------ maskeleme (test edilebilir)

    internal fun mask(s: String): String = EventLog.mask(s)

    private fun maskAlways(s: String): String = if (plainText && s.length <= PLAIN_MAX) s else mask(s)

    /**
     * Açık metin seçiliyken bile yalnızca kısa arayüz metinleri açık yazılır: sekme, başlık,
     * düğme. Sohbet alanının altındaki ya da ekranın ortasındaki tıklanamaz metinler maskeli.
     */
    internal fun showPlain(
        s: String, plain: Boolean, private: Boolean, clickable: Boolean, selected: Boolean, yRel: Float,
    ): Boolean {
        if (!plain || private) return false
        if (s.trim().length > PLAIN_MAX || s.contains('\n')) return false
        return clickable || selected || yRel < 0.2f || yRel > 0.8f
    }

    private fun rect(r: Rect) = "[${r.left},${r.top},${r.right},${r.bottom}]"

    private fun windowType(t: Int) = when (t) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "APPLICATION"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "IME"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "SYSTEM"
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "A11Y_OVERLAY"
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "DIVIDER"
        else -> t.toString()
    }

    private fun versionOf(ctx: Context, pkg: String): String = try {
        val pi = ctx.packageManager.getPackageInfo(pkg, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        "${pi.versionName} ($code)"
    } catch (e: Exception) {
        "?"
    }

    // ------------------------------------------------------------ "Kaydet" düğmesi

    /**
     * C2 öndeyken sağ kenarda küçük "Kaydet / Bitti" düğmesi. Eklenen görünümü döndürür; onu
     * servis tutar ve servis kapanınca bırakır (görünüm statik bir nesnede yaşamasın).
     * "Bitti"ye basılınca kaydedici kapanır ve [onDone] çağrılır (servis düğmeyi kaldırır).
     */
    fun showButton(service: AccessibilityService, wm: WindowManager, onSave: () -> Unit, onDone: () -> Unit): View? {
        val ctx: Context = service
        val density = ctx.resources.displayMetrics.density
        fun dp(v: Int) = Math.round(v * density)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xE60B1020.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), 0x66FFFFFF)
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun pill(text: String, color: Int, onClick: () -> Unit) = TextView(ctx).apply {
            this.text = text
            setTextColor(color)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { onClick() }
        }
        row.addView(pill("● Kaydet", 0xFFF87171.toInt()) {
            onSave()
            Toast.makeText(ctx, "Ekran kaydedildi (${count(ctx)})", Toast.LENGTH_SHORT).show()
        })
        row.addView(pill("Bitti", Color.WHITE) {
            armed = false
            onDone()
            Toast.makeText(ctx, "Kaydedici kapandı. Dosyayı ${ctx.getString(R.string.app_name)} → Ayarlar → Tanılama'dan paylaş.", Toast.LENGTH_LONG).show()
        })

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(4)
            y = ctx.resources.displayMetrics.heightPixels * 2 / 5
            windowAnimations = 0
        }
        return try {
            wm.addView(row, lp)
            row
        } catch (e: RuntimeException) {
            null
        }
    }

    fun hideButton(wm: WindowManager?, button: View?) {
        if (button == null) return
        try {
            wm?.removeView(button)
        } catch (ignored: RuntimeException) {
        }
    }
}
