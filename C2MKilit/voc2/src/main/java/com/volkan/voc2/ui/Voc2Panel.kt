package com.volkan.voc2.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.volkan.core.ui.Brand
import com.volkan.core.ui.DashboardScaffold
import com.volkan.core.ui.EventLogCard
import com.volkan.core.ui.HeroCard
import com.volkan.core.ui.HeroIcon
import com.volkan.core.ui.HeroPill
import com.volkan.core.ui.RowDivider
import com.volkan.core.ui.SectionCard
import com.volkan.core.ui.SectionTitle
import com.volkan.core.ui.SettingsTab
import com.volkan.core.ui.TabSpec
import com.volkan.core.ui.requestRelax
import com.volkan.voc2.C2Rules
import com.volkan.voc2.C2Targets
import com.volkan.core.Commitments
import com.volkan.core.ui.IconBadge
import com.volkan.core.ui.pendingStatus
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.Role

private val TABS = listOf(
    TabSpec("C2 Kilidi", Icons.Rounded.Shield),
    TabSpec("Ayarlar", Icons.Rounded.Settings),
)

/** VOC2 paneli: C2 kilidi ve ortak ayarlar (kurulum, sıkı mod, şifre, tanılama, güncelleme). */
@Composable
fun Voc2Panel(onLock: () -> Unit) {
    DashboardScaffold(TABS, onLock) { tab, state ->
        when (tab) {
            0 -> AppTab(tick = state.tick, serviceOn = state.serviceOn, strict = state.strict)
            else -> SettingsTab(state) {
                EventLogCard(state.tick) { C2RecorderSection(state.tick) }
            }
        }
    }
}

/** connected2.me sekme kilidi: durum, kilitlenen sekmeler ve hedef paket. */
@Composable
private fun AppTab(tick: Int, serviceOn: Boolean, strict: Boolean) {
    StatusHero(serviceOn = serviceOn, strict = strict)

    SectionTitle("Ekranlar")
    ScreensCard(tick)

    SectionTitle("Hedef uygulama")
    TargetCard()
}

@Composable
private fun StatusHero(serviceOn: Boolean, strict: Boolean) {
    HeroCard(if (serviceOn) Brand.active else Brand.alert) {
        HeroIcon(if (serviceOn) Icons.Rounded.VerifiedUser else Icons.Rounded.GppBad)
        Text(
            if (serviceOn) "Koruma aktif" else "Koruma kapalı",
            style = MaterialTheme.typography.headlineMedium,
            color = Brand.OnHero,
        )
        Text(
            if (serviceOn) "connected2.me'de izinli olmayan ekranlar kapalı."
            else "Erişilebilirlik servisini açmadan kilit çalışmaz. Ayarlar sekmesinden aç.",
            style = MaterialTheme.typography.bodyLarge,
            color = Brand.OnHeroMuted,
        )
        if (serviceOn) HeroPill(if (strict) "Sıkı mod açık" else "Sıkı mod kapalı", Icons.Rounded.Shield)
    }
}

/**
 * Kilitlenecek paketler. Altta son açılan birkaç uygulama listelenir (ana ekran, klavye ve
 * ayarlar hariç); C2'yi açıp buraya dönünce C2'nin paketi seçilip eklenir.
 */
@Composable
private fun TargetCard() {
    val ctx = LocalContext.current
    var targets by rememberSaveable { mutableStateOf(C2Targets.targets(ctx)) }
    var recent by remember { mutableStateOf(C2Targets.recent(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { recent = C2Targets.recent(ctx) }
    val list = targets.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    SectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = targets,
                onValueChange = { targets = it },
                label = { Text("Paket adı (virgülle ayır)") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Apps, contentDescription = null) },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                if (recent.isEmpty()) "Son görülen uygulama yok. C2'yi açıp buraya dön."
                else "Son görülen uygulamalar (ana ekran, klavye ve ayarlar hariç):",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            recent.forEach { pkg ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pkg,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { targets = (list + pkg).joinToString(",") },
                        enabled = pkg !in list,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (pkg in list) "Ekli" else "Ekle")
                    }
                }
            }
            Button(
                onClick = {
                    val saved = C2Targets.targets(ctx)
                    if (C2Targets.removesAny(saved, targets)) {
                        // Paket çıkarmak kilidi gevşetir: bekleme süresinden sonra.
                        requestRelax(ctx, C2Targets.KIND_TARGETS_SET, targets.trim(), "Hedef listesini değiştir")
                        targets = saved
                    } else {
                        C2Targets.setTargets(ctx, targets)
                        Toast.makeText(ctx, "Kaydedildi", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Kaydet") }
        }
    }
}

/**
 * İzinli ekran modeli: her ekran açık ya da kapalı. Kapalı ekran görünür olduğu sürece C2'nin
 * tamamı örtülür. Bir ekranı açmak bekleme süresinden sonra, kapatmak anında.
 */
@Composable
private fun ScreensCard(tick: Int) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val rules = remember { C2Rules.load(ctx) }
    val allowed = remember(tick, version) { C2Rules.userAllowed(ctx) }
    val blocked = remember(tick, version) { C2Rules.userBlocked(ctx) }
    val pending = remember(tick, version) { Commitments.list(ctx).filter { it.kind == C2Rules.KIND_SCREEN_ALLOW } }

    SectionCard {
        rules.rules.filterNot { it.hidden }.forEachIndexed { i, rule ->
            if (i > 0) RowDivider()
            val open = C2Rules.isAllowed(rule, allowed, blocked)
            val p = pending.firstOrNull { it.arg == rule.name }
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = open,
                        onValueChange = { on ->
                            if (on) {
                                requestRelax(ctx, C2Rules.KIND_SCREEN_ALLOW, rule.name, "Ekranı aç: ${rule.label}")
                            } else {
                                C2Rules.block(ctx, rule.name)
                                Commitments.cancel(ctx, C2Rules.KIND_SCREEN_ALLOW, rule.name)
                            }
                            version++
                        },
                        role = Role.Switch,
                    )
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(
                    if (open) Icons.Rounded.VerifiedUser else Icons.Rounded.Block,
                    if (open) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(rule.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            p != null -> "Açılacak · ${pendingStatus(ctx, p)}"
                            open -> "Açık"
                            else -> "Kapalı: ekran örtülür, Sohbet'e dönülür"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = open, onCheckedChange = null)
            }
        }
        RowDivider()
        Text(
            if (rules.verified) "Tanınmayan ekranlar kapalı (C2 güncellenip ekranlar değişirse kilit açılmaz)."
            else "Sohbet, hikâye, başka profil ve etiket ekranlarının imzaları henüz kaydedilmedi. Bu ekranlar " +
                "şimdilik açık ve olay günlüğüne yazılıyor. Ayarlar → Tanılama → C2 ekran kaydedici ile kaydedip " +
                "paylaş; kurallar eklenince tanınmayan ekranlar kapanacak.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}
