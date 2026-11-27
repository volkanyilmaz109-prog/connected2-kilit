package com.volkan.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.volkan.core.Commitments
import com.volkan.core.Core
import com.volkan.core.Healer
import com.volkan.core.R
import com.volkan.core.Sys

/** Ayarlar → Güçlendirme (ADB): bir kez verilen izinle kendini onarma (Faz 6). */
@Composable
fun HardenCard(tick: Int) {
    val ctx = LocalContext.current
    val appName = stringResource(R.string.app_name)
    var version by remember { mutableIntStateOf(0) }
    val granted = remember(tick) { Healer.canWriteSecure(ctx) }
    val self = remember(tick, version) { Healer.selfOn(ctx) }
    val partner = remember(tick, version) { Healer.partnerOn(ctx) }
    val devOpts = remember(tick, version) { Healer.devOptsOn(ctx) }
    val partnerName = if (Core.config.partnerService?.startsWith("com.volkan.voc2") == true) "VOC2" else "VOCD"
    var confirmPartner by remember { mutableStateOf(false) }
    var confirmDev by remember { mutableStateOf(false) }

    SectionCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.Terminal, if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("ADB izni", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (granted) "Verilmiş: aşağıdaki onarımlar çalışıyor"
                        else "Yok. Bilgisayardan bir kez şu komutu çalıştır (USB hata ayıklama açık olmalı):",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!granted) {
                val cmd = Healer.grantCommand(ctx)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(cmd, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalIconButton(onClick = { Sys.copyText(ctx, "ADB komutu", cmd) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Komutu kopyala")
                    }
                }
            }
        }
        RowDivider()
        HardenSwitch(
            title = "$appName servisini kendiliğinden aç",
            detail = "Erişilebilirlik servisi kapatılırsa geri açılır. Başka servislere dokunulmaz.",
            on = self,
            onChange = { on ->
                if (on) {
                    Healer.setSelf(ctx, true)
                    Commitments.cancel(ctx, Healer.KIND_SELF_OFF, "")
                } else {
                    requestRelax(ctx, Healer.KIND_SELF_OFF, "", "Servis onarımını kapat")
                }
                version++
            },
        )
        RowDivider()
        HardenSwitch(
            title = "$partnerName servisini de aç",
            detail = "Durmaya zorlanan uygulama kendini onaramaz; iki uygulama birbirini onarır. Şifreler ve paneller ayrı kalır.",
            on = partner,
            onChange = { on ->
                if (on) confirmPartner = true
                else requestRelax(ctx, Healer.KIND_PARTNER_OFF, "", "$partnerName onarımını kapat")
                version++
            },
        )
        RowDivider()
        HardenSwitch(
            title = "Geliştirici seçeneklerini kapalı tut",
            detail = "Açılırsa yeniden kapatılır. USB hata ayıklama da kapanır: ADB ile geri almak zorlaşır.",
            on = devOpts,
            onChange = { on ->
                if (on) confirmDev = true
                else requestRelax(ctx, Healer.KIND_DEVOPTS_OFF, "", "Geliştirici seçeneklerini serbest bırak")
                version++
            },
        )
    }

    if (confirmPartner) {
        AlertDialog(
            onDismissRequest = { confirmPartner = false },
            title = { Text("$partnerName servisi de onarılsın mı?") },
            text = { Text("$partnerName'nin erişilebilirlik servisi kapatılırsa $appName onu geri açar. Kapatmak bekleme süresinden sonra yürürlüğe girer.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmPartner = false
                    Healer.setPartner(ctx, true)
                    Commitments.cancel(ctx, Healer.KIND_PARTNER_OFF, "")
                    version++
                }) { Text("Onar") }
            },
            dismissButton = { TextButton(onClick = { confirmPartner = false }) { Text("Vazgeç") } },
        )
    }
    if (confirmDev) {
        AlertDialog(
            onDismissRequest = { confirmDev = false },
            title = { Text("Geliştirici seçenekleri kapalı tutulsun mu?") },
            text = {
                Text(
                    "Geliştirici seçenekleri ve USB hata ayıklama kapanır, açılırsa yeniden kapatılır. Bilgisayardan " +
                        "ADB komutu çalıştırmak gerekirse önce bu ayarı kapat (bekleme süresinden sonra yürürlüğe girer). " +
                        "Diğer ADB adımlarını bunu açmadan önce tamamla.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDev = false
                    Healer.setDevOpts(ctx, true)
                    Commitments.cancel(ctx, Healer.KIND_DEVOPTS_OFF, "")
                    version++
                }) { Text("Kapalı tut") }
            },
            dismissButton = { TextButton(onClick = { confirmDev = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun HardenSwitch(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, onValueChange = onChange, role = Role.Switch)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, onCheckedChange = null)
    }
}
