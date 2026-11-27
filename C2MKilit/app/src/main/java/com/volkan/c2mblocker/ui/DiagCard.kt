package com.volkan.c2mblocker.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.volkan.c2mblocker.BuildConfig
import com.volkan.c2mblocker.C2Recorder
import com.volkan.c2mblocker.EventLog
import com.volkan.c2mblocker.R
import com.volkan.c2mblocker.Sys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ayarlar → Tanılama: olay günlüğü ve C2 ekran kaydedici. İkisi de yalnızca bu telefonda
 * tutulur; dışarı yalnızca "Paylaş"a basınca çıkar.
 */
@Composable
internal fun DiagnosticsCard(tick: Int) {
    val ctx = LocalContext.current
    val appName = ctx.getString(R.string.app_name)
    val scope = rememberCoroutineScope()
    var showLog by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    // Sayılar arka planda okunur; günlük dosyası her saniye yeniden ayrıştırılmaz (sayaç).
    val logCount by produceState(0, tick, version) {
        value = withContext(Dispatchers.IO) { EventLog.count(ctx) }
    }
    val screens by produceState(0, tick, version) {
        value = withContext(Dispatchers.IO) { C2Recorder.count(ctx) }
    }
    var armed by remember(tick) { mutableStateOf(C2Recorder.armed) }
    var plain by remember { mutableStateOf(C2Recorder.plainText) }

    SectionCard {
        ActionRow(
            Icons.Rounded.ListAlt,
            "Olay günlüğü",
            "$logCount kayıt · koruma, site, C2 katmanı, yönlendirme",
            onClick = { showLog = true },
        )
        RowDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.FiberManualRecord, MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("C2 ekran kaydedici", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (armed) "Açık. C2'de sağ kenardaki ● Kaydet düğmesine bas; bitince Bitti."
                        else "$screens ekran kaydedildi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                "Ekranın yapısını (düğme kimlikleri, konumlar, seçili sekme) kaydeder. Metinler " +
                    "maskeli yazılır: yalnızca ilk harf ve uzunluk. Sohbet içeriği hiçbir durumda " +
                    "dosyaya girmez. Keşfet ve Shuffle kilitli kalır; bu sekmeler yönlendirme " +
                    "anında kendiliğinden kaydedilir.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = plain,
                        onValueChange = { plain = it; C2Recorder.plainText = it },
                        role = Role.Switch,
                    )
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Icon(
                    Icons.Rounded.TextFields, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    "Kısa arayüz metinlerini açık yaz (sekme, başlık, düğme)",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = plain, onCheckedChange = null)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        armed = !armed
                        C2Recorder.armed = armed
                        if (armed) {
                            Toast.makeText(
                                ctx, "C2'yi aç; kaydetmek istediğin her ekranda ● Kaydet'e bas",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(if (armed) "Durdur" else "Kaydı başlat") }
                OutlinedButton(
                    onClick = { Sys.shareFile(ctx, C2Recorder.file(ctx), "$appName C2 ekranları") },
                    enabled = screens > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Paylaş") }
            }
            if (screens > 0) {
                TextButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { C2Recorder.clear(ctx) }
                            version++
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Kayıtları sil") }
            }
        }
    }
    Text(
        "Günlük ve kayıtlar yalnızca bu telefonda tutulur, hiçbir yere kendiliğinden gönderilmez.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )

    if (showLog) {
        EventLogDialog(
            appName = appName,
            onCleared = { version++ },
            onDismiss = { showLog = false },
        )
    }
}

@Composable
private fun EventLogDialog(appName: String, onCleared: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    val entries by produceState<List<EventLog.Entry>?>(null, version) {
        value = withContext(Dispatchers.IO) { EventLog.entries(ctx) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Olay günlüğü") },
        text = {
            val list = entries
            if (list == null) {
                Text("Okunuyor…", style = MaterialTheme.typography.bodyMedium)
            } else if (list.isEmpty()) {
                Text("Henüz kayıt yok.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(list) { e ->
                        Text(
                            EventLog.display(e),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }
        },
        // Dışa aktarma ve temizleme dosya işi: arka planda yapılır, bitince paylaşım açılır.
        confirmButton = {
            TextButton(
                enabled = !working,
                onClick = {
                    working = true
                    scope.launch {
                        val f = runCatching {
                            withContext(Dispatchers.IO) { EventLog.exportFile(ctx, appName, BuildConfig.VERSION_NAME) }
                        }.getOrNull()
                        working = false
                        if (f != null) Sys.shareFile(ctx, f, "$appName olay günlüğü")
                        else Toast.makeText(ctx, "Günlük dışa aktarılamadı", Toast.LENGTH_SHORT).show()
                    }
                },
            ) { Text("Paylaş") }
        },
        dismissButton = {
            Row {
                TextButton(
                    enabled = !working,
                    onClick = {
                        working = true
                        scope.launch {
                            withContext(Dispatchers.IO) { EventLog.clear(ctx) }
                            working = false
                            version++
                            onCleared()
                        }
                    },
                ) { Text("Temizle") }
                TextButton(onClick = onDismiss) { Text("Kapat") }
            }
        },
    )
}
