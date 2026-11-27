package com.volkan.voc2

import android.content.Context
import com.volkan.core.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * İzinli ekran modeli (Faz 4). Kurallar veri olarak tutulur (assets/c2_rules.json): C2
 * güncellenip ekran kimlikleri değişirse kod değiştirmeden kural dosyası güncellenir.
 *
 * Her kural bir ekranın imzasıdır (seçili alt sekme, görünüm kimlikleri, metinler, etkinlik
 * sınıfı) ve ekranın açık mı kapalı mı olduğunu söyler. İlk tutan kural geçerlidir. Hiçbir kural
 * tutmazsa ekran "tanınmadı": kural dosyası doğrulanmışsa ([RuleSet.verified]) ve politika
 * "block" ise kapatılır (fail-closed), doğrulanmamışsa açık kalır ve günlüğe yazılır.
 */
object C2Rules {
    const val ASSET = "c2_rules.json"
    private const val KEY_USER_ALLOWED = "c2_user_allowed"
    private const val KEY_USER_BLOCKED = "c2_user_blocked"
    /** Gecikmeli istek türü: kapalı bir ekranı açmak (gevşetme). */
    const val KIND_SCREEN_ALLOW = "screen_allow"

    data class Rule(
        val name: String,
        val label: String,
        val allow: Boolean,
        /** Alt menüde seçili sekme (0 = en sol). */
        val selectedTab: Int? = null,
        val idsAll: List<String> = emptyList(),
        val idsAny: List<String> = emptyList(),
        val textsAll: List<String> = emptyList(),
        val classContains: String? = null,
        /** Panelde ayrı satır olarak gösterilmez (başka bir kuralın yedeği). */
        val hidden: Boolean = false,
    ) {
        val hasCondition: Boolean
            get() = selectedTab != null || idsAll.isNotEmpty() || idsAny.isNotEmpty() ||
                textsAll.isNotEmpty() || classContains != null
    }

    data class RuleSet(val version: Int, val verified: Boolean, val blockUnknown: Boolean, val rules: List<Rule>) {
        /** Kapalı olduğunda sekmesi önleyici olarak kaplanacak alt sekmeler. */
        fun blockedTabs(userAllowed: Set<String>, userBlocked: Set<String>): Set<Int> =
            rules.filter { it.selectedTab != null && !isAllowed(it, userAllowed, userBlocked) }.mapNotNull { it.selectedTab }.toSet()
    }

    /** Ekran hakkında sorulabilecekler. Gerçeği servis sağlar; testte sahtesi kullanılır. */
    interface Probe {
        fun selectedTab(): Int?
        fun hasId(id: String): Boolean
        fun hasText(text: String): Boolean
        fun activityClass(): String?
    }

    data class Decision(val rule: Rule?, val allow: Boolean, val reason: String)

    fun isAllowed(rule: Rule, userAllowed: Set<String>, userBlocked: Set<String>): Boolean =
        (rule.allow || rule.name in userAllowed) && rule.name !in userBlocked

    fun matches(rule: Rule, p: Probe): Boolean {
        if (!rule.hasCondition) return false
        if (rule.selectedTab != null && p.selectedTab() != rule.selectedTab) return false
        if (rule.classContains != null && p.activityClass()?.contains(rule.classContains, ignoreCase = true) != true) return false
        if (rule.idsAll.any { !p.hasId(it) }) return false
        if (rule.idsAny.isNotEmpty() && rule.idsAny.none { p.hasId(it) }) return false
        if (rule.textsAll.any { !p.hasText(it) }) return false
        return true
    }

    fun decide(set: RuleSet, p: Probe, userAllowed: Set<String>, userBlocked: Set<String>): Decision {
        for (r in set.rules) {
            if (matches(r, p)) return Decision(r, isAllowed(r, userAllowed, userBlocked), "kural: ${r.name}")
        }
        val block = set.verified && set.blockUnknown
        return Decision(null, !block, if (block) "tanınmadı → kapalı" else "tanınmadı (kurallar doğrulanmadı) → açık")
    }

    // ------------------------------------------------------------ dosya

    fun parse(json: String): RuleSet {
        val o = JSONObject(json)
        val arr = o.optJSONArray("screens") ?: JSONArray()
        val rules = (0 until arr.length()).map { i ->
            val r = arr.getJSONObject(i)
            val m = r.optJSONObject("match") ?: JSONObject()
            Rule(
                name = r.getString("name"),
                label = r.optString("label", r.getString("name")),
                allow = r.optBoolean("allow", false),
                selectedTab = if (m.has("selectedTab")) m.getInt("selectedTab") else null,
                idsAll = strings(m.optJSONArray("idsAll")),
                idsAny = strings(m.optJSONArray("idsAny")),
                textsAll = strings(m.optJSONArray("textsAll")),
                classContains = m.optString("class").takeIf { it.isNotEmpty() },
                hidden = r.optBoolean("hidden", false),
            )
        }
        return RuleSet(
            version = o.optInt("version", 1),
            verified = o.optBoolean("verified", false),
            blockUnknown = o.optString("unknown", "block") == "block",
            rules = rules,
        )
    }

    private fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }

    @Volatile
    private var loaded: RuleSet? = null

    fun load(ctx: Context): RuleSet = loaded ?: try {
        parse(ctx.assets.open(ASSET).bufferedReader().use { it.readText() })
    } catch (e: Exception) {
        RuleSet(0, verified = false, blockUnknown = true, rules = emptyList())
    }.also { loaded = it }

    // ------------------------------------------------------------ kullanıcının değişiklikleri

    fun userAllowed(ctx: Context): Set<String> = readSet(ctx, KEY_USER_ALLOWED)
    fun userBlocked(ctx: Context): Set<String> = readSet(ctx, KEY_USER_BLOCKED)

    /** Bir ekranı kapatmak anında (sıkılaştırma). */
    fun block(ctx: Context, name: String) {
        writeSet(ctx, KEY_USER_ALLOWED, userAllowed(ctx) - name)
        val rule = load(ctx).rules.firstOrNull { it.name == name }
        if (rule?.allow == true) writeSet(ctx, KEY_USER_BLOCKED, userBlocked(ctx) + name)
    }

    /** Bir ekranı açmak: yalnızca gecikmeli istek süresi dolunca çağrılır. */
    fun allow(ctx: Context, name: String) {
        writeSet(ctx, KEY_USER_BLOCKED, userBlocked(ctx) - name)
        val rule = load(ctx).rules.firstOrNull { it.name == name }
        if (rule?.allow == false) writeSet(ctx, KEY_USER_ALLOWED, userAllowed(ctx) + name)
    }

    private fun readSet(ctx: Context, key: String): Set<String> =
        Prefs.of(ctx).getString(key, "").orEmpty().split(',').filter { it.isNotEmpty() }.toSet()

    private fun writeSet(ctx: Context, key: String, set: Set<String>) {
        Prefs.of(ctx).edit().putString(key, set.sorted().joinToString(",")).apply()
    }
}
