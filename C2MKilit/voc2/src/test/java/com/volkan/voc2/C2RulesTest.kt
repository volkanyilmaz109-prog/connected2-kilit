package com.volkan.voc2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class C2RulesTest {
    private class FakeProbe(
        val tab: Int? = null,
        val ids: Set<String> = emptySet(),
        val texts: Set<String> = emptySet(),
        val cls: String? = null,
    ) : C2Rules.Probe {
        override fun selectedTab() = tab
        override fun hasId(id: String) = id in ids
        override fun hasText(text: String) = text in texts
        override fun activityClass() = cls
    }

    private val shipped: C2Rules.RuleSet by lazy {
        C2Rules.parse(File("src/main/assets/c2_rules.json").readText())
    }

    @Test
    fun shippedRulesFollowTheUsersDecisions() {
        // Kararlar: sohbet listesi ve kendi profili açık; Keşfet, Shuffle, Promote kapalı.
        fun d(p: C2Rules.Probe) = C2Rules.decide(shipped, p, emptySet(), emptySet())
        assertFalse(d(FakeProbe(tab = 0)).allow)
        assertTrue(d(FakeProbe(tab = 1)).allow)
        assertFalse(d(FakeProbe(tab = 2)).allow)
        assertFalse(d(FakeProbe(tab = 3)).allow)
        assertTrue(d(FakeProbe(tab = 4)).allow)
        // Shuffle metni, Sohbet sekmesi seçili görünse bile kapatır.
        assertFalse(d(FakeProbe(tab = 1, texts = setOf("Shuffle", "Filtrele"))).allow)
        assertEquals(setOf(0, 2, 3), shipped.blockedTabs(emptySet(), emptySet()))
    }

    @Test
    fun unknownScreensStayOpenUntilRulesAreVerified() {
        assertFalse(shipped.verified)
        val d = C2Rules.decide(shipped, FakeProbe(), emptySet(), emptySet())
        assertNull(d.rule)
        assertTrue(d.allow)
        val verified = shipped.copy(verified = true)
        assertFalse(C2Rules.decide(verified, FakeProbe(), emptySet(), emptySet()).allow)
        assertTrue(C2Rules.decide(verified.copy(blockUnknown = false), FakeProbe(), emptySet(), emptySet()).allow)
    }

    @Test
    fun userOverridesWin() {
        assertTrue(C2Rules.decide(shipped, FakeProbe(tab = 3), setOf("promote"), emptySet()).allow)
        assertFalse(C2Rules.decide(shipped, FakeProbe(tab = 4), emptySet(), setOf("profil")).allow)
        assertEquals(setOf(0, 2), shipped.blockedTabs(setOf("promote"), emptySet()))
    }

    @Test
    fun idAndClassConditions() {
        val set = C2Rules.RuleSet(1, true, true, listOf(
            C2Rules.Rule("hikaye", "Hikâye", allow = false, idsAny = listOf("story_viewer", "story_pager")),
            C2Rules.Rule("sohbet_ekrani", "Sohbet", allow = true, idsAll = listOf("message_input", "toolbar"), classContains = "Chat"),
        ))
        assertFalse(C2Rules.decide(set, FakeProbe(ids = setOf("story_pager")), emptySet(), emptySet()).allow)
        assertTrue(C2Rules.decide(set, FakeProbe(ids = setOf("message_input", "toolbar"), cls = "x.ChatActivity"), emptySet(), emptySet()).allow)
        // Koşulun biri eksik: tanınmadı, doğrulanmış kurallarda kapalı.
        assertFalse(C2Rules.decide(set, FakeProbe(ids = setOf("message_input")), emptySet(), emptySet()).allow)
        // Koşulsuz kural hiçbir şeye uymaz.
        assertFalse(C2Rules.matches(C2Rules.Rule("bos", "Boş", allow = true), FakeProbe()))
    }
}
