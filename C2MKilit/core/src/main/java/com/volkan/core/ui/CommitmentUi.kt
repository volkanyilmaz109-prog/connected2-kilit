package com.volkan.core.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.volkan.core.Commitments
import com.volkan.core.DelayClock
import com.volkan.core.Pending
import com.volkan.core.R

/**
 * Bir gevşetme isteği oluşturur ve ne zaman yürürlüğe gireceğini söyler. Aynı istek zaten
 * bekliyorsa süre yeniden başlamaz.
 */
fun requestRelax(ctx: Context, kind: String, arg: String, label: String, needsConfirm: Boolean = false): Pending {
    val p = Commitments.request(ctx, kind, arg, label, needsConfirm)
    val left = Commitments.formatHours(p.remainingMs(DelayClock.now(ctx)))
    Toast.makeText(
        ctx,
        "$label: $left sonra yürürlüğe girecek. Ayarlar → Bekleyen istekler'den iptal edebilirsin.",
        Toast.LENGTH_LONG,
    ).show()
    return p
}

/** "23 sa 10 dk sonra" ya da "Hazır". */
fun pendingStatus(ctx: Context, p: Pending): String {
    val left = p.remainingMs(DelayClock.now(ctx))
    return if (left == 0L) "Hazır" else "${Commitments.formatHours(left)} sonra"
}

/** Ayarlar → Bekleyen istekler. Süre dolunca bildirim gelmez; burada görünür. */
@Composable
fun PendingCard(tick: Int) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val list = remember(tick, version) { Commitments.list(ctx) }

    SectionCard {
        if (list.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.HourglassTop, MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Text(
                    "Bekleyen istek yok. Korumayı gevşeten her değişiklik bekleme süresinden sonra yürürlüğe girer; " +
                        "sıkılaştırmalar anında.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        list.forEachIndexed { i, p ->
            if (i > 0) RowDivider()
            val due = p.isDue(DelayClock.now(ctx))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(Icons.Rounded.HourglassTop, if (due) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (due && p.needsConfirm) "Hazır · uygulamak için dokun" else pendingStatus(ctx, p),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (due && p.needsConfirm) {
                    TextButton(onClick = {
                        Commitments.confirm(ctx, p.id)
                        version++
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Uygula") }
                }
                TextButton(onClick = {
                    Commitments.cancel(ctx, p.id)
                    version++
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("İptal et") }
            }
        }
    }
}

/** Bekleme süresi: uzatmak anında, kısaltmak mevcut süre kadar bekler. */
@Composable
fun DelayRow(tick: Int) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val current = remember(tick, version) { Commitments.delayMs(ctx) }
    ActionRow(
        Icons.Rounded.Schedule,
        "Bekleme süresi: ${Commitments.formatHours(current)}",
        "Uzatmak anında; kısaltmak şimdiki süre kadar bekler",
    ) { open = true }
    if (open) {
        var choice by remember { mutableStateOf(current) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Bekleme süresi") },
            text = {
                Column {
                    Commitments.DELAY_OPTIONS.forEach { ms ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected = choice == ms, onClick = { choice = ms }, role = Role.RadioButton),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = choice == ms, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(Commitments.formatHours(ms))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    if (Commitments.changeDelay(ctx, choice)) {
                        Toast.makeText(ctx, "Bekleme süresi ${Commitments.formatHours(choice)}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(
                            ctx, "Kısaltma ${Commitments.formatHours(current)} sonra yürürlüğe girecek",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    version++
                }) { Text("Tamam") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Vazgeç") } },
        )
    }
}

/** "Uygulamayı kaldır": istek → bekleme → yöneticilik kalkar, kaldırma ekranı açılır. */
@Composable
fun UninstallRow() {
    val ctx = LocalContext.current
    val appName = stringResource(R.string.app_name)
    var ask by remember { mutableStateOf(false) }
    ActionRow(Icons.Rounded.DeleteForever, "$appName'yi kaldır", "Bekleme süresinden sonra kaldırma ekranı açılır") {
        ask = true
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null) },
            title = { Text("$appName kaldırılsın mı?") },
            text = {
                Text(
                    "İstek ${Commitments.formatHours(Commitments.delayMs(ctx))} sonra hazır olur. O zaman panelde " +
                        "\"Uygula\"ya basınca cihaz yöneticisi kapanır ve kaldırma ekranı açılır. İstediğin an iptal edebilirsin.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ask = false
                    requestRelax(ctx, Commitments.KIND_UNINSTALL, "", "$appName'yi kaldır", needsConfirm = true)
                }) { Text("İstek oluştur") }
            },
            dismissButton = { TextButton(onClick = { ask = false }) { Text("Vazgeç") } },
        )
    }
}

/** Kurulumda bekleme süresi seçimi (önerilen 24 saat). */
@Composable
fun DelayPicker(selected: Long, onSelect: (Long) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Gevşetmeler ne kadar sonra yürürlüğe girsin?", style = MaterialTheme.typography.titleMedium)
        Text(
            "Engeli ya da sıkı modu kapatmak, site silmek, korumayı geçici kapatmak bu süre kadar bekler. " +
                "Sıkılaştırmalar anında. Sonra uzatabilirsin; kısaltmak da bu süre kadar bekler.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Commitments.DELAY_OPTIONS.forEach { ms ->
                FilterChip(
                    selected = selected == ms,
                    onClick = { onSelect(ms) },
                    label = { Text(Commitments.formatHours(ms) + if (ms == Commitments.DEFAULT_DELAY_MS) " (önerilen)" else "") },
                )
            }
        }
    }
}
