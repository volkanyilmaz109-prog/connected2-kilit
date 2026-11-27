package com.volkan.c2mblocker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.volkan.c2mblocker.BrowserApps
import com.volkan.c2mblocker.SiteBlocklist
import com.volkan.c2mblocker.VocdActions
import com.volkan.core.Commitments
import com.volkan.core.Sys
import com.volkan.core.ui.requestRelax
import com.volkan.core.ui.ActionRow
import com.volkan.core.ui.DashboardScaffold
import com.volkan.core.ui.EventLogCard
import com.volkan.core.ui.IconBadge
import com.volkan.core.ui.RowDivider
import com.volkan.core.ui.SectionCard
import com.volkan.core.ui.SectionTitle
import com.volkan.core.ui.SettingsTab
import com.volkan.core.ui.TabSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TABS = listOf(
    TabSpec("Siteler", Icons.Rounded.Public),
    TabSpec("Ayarlar", Icons.Rounded.Settings),
)

/** VOCD paneli: site engeli, Özel DNS, tanılama ve ortak ayarlar. Engelli site listesi ayrı ekran. */
@Composable
fun VocdPanel(onLock: () -> Unit) {
    var sitesOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = sitesOpen) { sitesOpen = false }
    AnimatedContent(
        targetState = sitesOpen,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
        label = "sites",
    ) { open ->
        if (open) {
            SitesScreen(onBack = { sitesOpen = false })
        } else {
            DashboardScaffold(TABS, onLock) { tab, state ->
                when (tab) {
                    0 -> SitesTab(tick = state.tick, serviceOn = state.serviceOn, onOpenSites = { sitesOpen = true })
                    else -> SettingsTab(state) { EventLogCard(state.tick) }
                }
            }
        }
    }
}

/** Site engelleme: tarayıcı kontrolü, engelli liste ve sistem genelinde DNS filtresi. */
@Composable
private fun SitesTab(tick: Int, serviceOn: Boolean, onOpenSites: () -> Unit) {
    val ctx = LocalContext.current
    // Dosya, ağ ve paket sorguları arayüz iş parçacığında yapılmaz.
    val loadedCount by produceState(SiteBlocklist.cachedSize(), SiteJobs.generation) {
        value = withContext(Dispatchers.IO) { SiteBlocklist.all(ctx).size }
    }
    val siteCount = loadedCount ?: 0
    val siteBlocks = remember(tick) { SiteBlocklist.blockCount(ctx) }
    var showCounters by remember { mutableStateOf(SiteBlocklist.showCounters(ctx)) }
    var sitesOn by remember(tick) { mutableStateOf(SiteBlocklist.isEnabled(ctx)) }
    val net by rememberNetState()
    val dnsOn = net?.privateDnsHost != null
    val browserCount by produceState<Int?>(null) {
        value = withContext(Dispatchers.IO) { BrowserApps.packages(ctx).size }
    }

    SitesHero(
        siteCount = siteCount,
        blockCount = siteBlocks,
        // Liste daha yüklenmediyse "boş" deme.
        browser = browserBlockState(serviceOn, sitesOn, loadedCount ?: 1),
        dnsOn = dnsOn,
        showCounters = showCounters,
    )

    SectionTitle("Tarayıcı")
    SectionCard {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = sitesOn,
                    onValueChange = { on ->
                        if (on) {
                            sitesOn = true
                            SiteBlocklist.setEnabled(ctx, true)
                            Commitments.cancel(ctx, VocdActions.SITES_OFF, "")
                        } else {
                            requestRelax(ctx, VocdActions.SITES_OFF, "", "Tarayıcı engelini kapat")
                        }
                    },
                    role = Role.Switch,
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(Icons.Rounded.Language, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Tarayıcılarda engelle", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Listedeki siteler telefondaki tüm tarayıcılarda açılmaz, VPN açıkken de. " +
                        "Bulunan tarayıcı: ${browserCount ?: "…"}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = sitesOn, onCheckedChange = null)
        }
        RowDivider()
        ActionRow(
            Icons.Rounded.Public,
            "Engelli siteler",
            if (showCounters) "%,d site · %,d kez engellendi".format(siteCount, siteBlocks) else "Listeyi düzenle",
            onClick = onOpenSites,
        )
        RowDivider()
        // Engelin çalıştığını görmek için gerçek bir siteyi açmaya hiç gerek yok (Faz 5.5).
        ActionRow(
            Icons.Rounded.VerifiedUser,
            "Engeli test et",
            "Her zaman engelli zararsız bir test adresi açılır; engel ekranı çıkmalı",
            onClick = { Sys.openUrl(ctx, SiteBlocklist.TEST_URL) },
        )
    }

    SectionTitle("Uygulama engelle")
    AppBlockCard(tick)

    SectionTitle("Tüm uygulamalarda filtre")
    PrivateDnsCard(net)
    DnsLockCard(tick)

    SectionTitle("Tanılama")
    SiteDiagCard(tick)
    SectionCard {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = showCounters,
                    onValueChange = { showCounters = it; SiteBlocklist.setShowCounters(ctx, it) },
                    role = Role.Switch,
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Sayaçları göster", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Engelli site ve engelleme sayıları. Varsayılan olarak gizli.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = showCounters, onCheckedChange = null)
        }
    }
}

