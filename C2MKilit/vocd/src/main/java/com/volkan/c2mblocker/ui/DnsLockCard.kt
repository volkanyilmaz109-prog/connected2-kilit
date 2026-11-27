package com.volkan.c2mblocker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.volkan.c2mblocker.DnsLock
import com.volkan.core.Commitments
import com.volkan.core.Healer
import com.volkan.core.ui.RowDivider
import com.volkan.core.ui.SectionCard
import com.volkan.core.ui.pendingStatus
import com.volkan.core.ui.requestRelax

/** Faz 6: Özel DNS'i zorla. ADB izni gerekir (Ayarlar → Güçlendirme). Kapatmak gecikmeli. */
@Composable
internal fun DnsLockCard(tick: Int) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val granted = remember(tick) { Healer.canWriteSecure(ctx) }
    val on = remember(tick, version) { DnsLock.isOn(ctx) }
    val host = remember(tick, version) { DnsLock.host(ctx) }
    val pending = remember(tick, version) { Commitments.find(ctx, DnsLock.KIND_OFF) }

    SectionCard {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = on,
                    enabled = granted || on,
                    onValueChange = { want ->
                        if (want) {
                            DnsLock.enable(ctx, host)
                            Commitments.cancel(ctx, DnsLock.KIND_OFF, "")
                        } else {
                            requestRelax(ctx, DnsLock.KIND_OFF, "", "Özel DNS zorlamasını kapat")
                        }
                        version++
                    },
                    role = Role.Switch,
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Özel DNS'i zorla", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        pending != null -> "Kapanacak · ${pendingStatus(ctx, pending)}"
                        !granted -> "ADB izni gerekir: Ayarlar → Güçlendirme"
                        on -> "Açık: ayar değiştirilirse geri yazılır. VPN açıkken atlanabilir."
                        else -> "Kapalı"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = on, onCheckedChange = null, enabled = granted || on)
        }
        if (granted) {
            DnsFilters.ALL.forEach { f ->
                RowDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = f.host == host,
                            onClick = {
                                // Sunucu seçmek / değiştirmek sıkılaştırma: listedekilerin hepsi filtreli.
                                DnsLock.enable(ctx, f.host)
                                version++
                            },
                            role = Role.RadioButton,
                        )
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = on && f.host == host, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(f.name, style = MaterialTheme.typography.bodyLarge)
                        Text(f.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
