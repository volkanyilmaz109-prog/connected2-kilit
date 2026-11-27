package com.volkan.core.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import com.volkan.core.EventLog
import com.volkan.core.R
import com.volkan.core.Sys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import com.volkan.core.Core

/**
 * Ayarlar → Tanılama: olay günlüğü. Yalnızca bu telefonda tutulur; dışarı yalnızca
 * "Paylaş"a basınca çıkar. [extra] aynı kartın altına eklenir (VOC2'de C2 ekran kaydedici).
 */
@Composable
fun EventLogCard(tick: Int, extra: (@Composable ColumnScope.() -> Unit)? = null) {
    val ctx = LocalContext.current
    val appName = ctx.getString(R.string.app_name)
    var showLog by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    // Sayı arka planda okunur; günlük dosyası her saniye yeniden ayrıştırılmaz (sayaç).
    val logCount by produceState(0, tick, version) {
        value = withContext(Dispatchers.IO) { EventLog.count(ctx) }
    }

    SectionCard {
        ActionRow(
            Icons.Rounded.ListAlt,
            "Olay günlüğü",
            "$logCount kayıt · koruma, engel, yönlendirme",
            onClick = { showLog = true },
        )
        if (extra != null) {
            RowDivider()
            extra()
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
                            withContext(Dispatchers.IO) { EventLog.exportFile(ctx, appName, Core.config.versionName) }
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
