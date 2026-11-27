package com.volkan.c2mblocker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AppBlocking
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.volkan.c2mblocker.AppBlocklist
import com.volkan.c2mblocker.VocdActions
import com.volkan.core.Commitments
import com.volkan.core.ui.ActionRow
import com.volkan.core.ui.IconBadge
import com.volkan.core.ui.RowDivider
import com.volkan.core.ui.SectionCard
import com.volkan.core.ui.pendingStatus
import com.volkan.core.ui.requestRelax
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Uygulama engelle": listedeki uygulama açılınca engel katmanı tüm uygulamayı kaplar.
 * Eklemek anında, çıkarmak bekleme süresinden sonra.
 */
@Composable
internal fun AppBlockCard(tick: Int) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    val blocked = remember(tick, version) { AppBlocklist.all(ctx).sorted() }
    val pending = remember(tick, version) { Commitments.list(ctx).filter { it.kind == VocdActions.APP_UNBLOCK } }

    SectionCard {
        if (blocked.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.AppBlocking, MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Text(
                    "Engelli uygulama yok. Alan adı engelinin kapatamadığı içerik uygulamaları için: " +
                        "listedeki uygulama açılınca ekranın tamamı kaplanır.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        blocked.forEachIndexed { i, pkg ->
            if (i > 0) RowDivider()
            val label = remember(pkg) { AppBlocklist.labelOf(ctx, pkg) }
            val p = pending.firstOrNull { it.arg == pkg }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (p != null) {
                    TextButton(onClick = { Commitments.cancel(ctx, p.id); version++ }) {
                        Text("Çıkarılacak · ${pendingStatus(ctx, p)} · iptal")
                    }
                } else {
                    TextButton(onClick = {
                        requestRelax(ctx, VocdActions.APP_UNBLOCK, pkg, "Uygulama engelini kaldır: $label")
                        version++
                    }) { Text("Çıkar") }
                }
            }
        }
        RowDivider()
        ActionRow(Icons.Rounded.Add, "Uygulama ekle", "Eklemek anında; çıkarmak bekleme süresinden sonra") {
            picking = true
        }
    }

    if (picking) {
        val apps by produceState<List<AppBlocklist.App>?>(null) {
            value = withContext(Dispatchers.IO) { AppBlocklist.launchable(ctx) }
        }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Engellenecek uygulama") },
            text = {
                val list = apps
                if (list == null) {
                    Text("Uygulamalar okunuyor…")
                } else {
                    LazyColumn {
                        items(list.filter { it.pkg !in blocked }, key = { it.pkg }) { app ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                    AppBlocklist.add(ctx, app.pkg)
                                    picking = false
                                    version++
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                    Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Kapat") } },
        )
    }
}
