package com.volkan.c2mblocker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

import com.volkan.core.ui.Brand
import com.volkan.core.ui.HeroCard
import com.volkan.core.ui.HeroIcon
import com.volkan.core.ui.HeroPill
import com.volkan.core.ui.HeroStat
import com.volkan.core.ui.HeroWarning

/** Tarayıcı engelinin gerçek durumu: servis, anahtar ve listenin üçü birlikte. */
internal enum class BrowserBlock { Active, ServiceOff, SwitchOff, EmptyList }

internal fun browserBlockState(serviceOn: Boolean, switchOn: Boolean, siteCount: Int): BrowserBlock = when {
    !serviceOn -> BrowserBlock.ServiceOff
    !switchOn -> BrowserBlock.SwitchOff
    siteCount == 0 -> BrowserBlock.EmptyList
    else -> BrowserBlock.Active
}

@Composable
internal fun SitesHero(siteCount: Int, blockCount: Int, browser: BrowserBlock, dnsOn: Boolean, showCounters: Boolean) {
    // Servis kapalıyken tarayıcı engeli hiç çalışmaz: kart kırmızı olur ve nedenini yazar.
    val ok = browser != BrowserBlock.ServiceOff && (browser == BrowserBlock.Active || dnsOn)
    HeroCard(if (ok) Brand.active else Brand.alert) {
        HeroIcon(if (ok) Icons.Rounded.Public else Icons.Rounded.GppBad)
        when (browser) {
            BrowserBlock.ServiceOff -> HeroWarning(
                "Servis kapalı — engel çalışmıyor",
                "Erişilebilirlik servisi kapalıyken tarayıcılarda site engellenmez. Ayarlar sekmesinden aç.",
            )
            BrowserBlock.EmptyList -> HeroWarning(
                "Liste boş",
                "Engellenecek site yok. Aşağıdaki \"Engelli siteler\" bölümünden ekle.",
            )
            else -> Unit
        }
        // Sayaçlar varsayılan gizli: bakma isteği doğurmasın, kontrol hedefi olmasın.
        if (showCounters) {
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                HeroStat("%,d".format(siteCount), "engelli site")
                HeroStat("%,d".format(blockCount), "kez engellendi")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroPill(
                when (browser) {
                    BrowserBlock.Active -> "Tarayıcı açık"
                    BrowserBlock.ServiceOff -> "Tarayıcı: servis kapalı"
                    BrowserBlock.SwitchOff -> "Tarayıcı kapalı"
                    BrowserBlock.EmptyList -> "Tarayıcı: liste boş"
                },
                Icons.Rounded.Public,
            )
            HeroPill(if (dnsOn) "Özel DNS açık" else "Özel DNS kapalı", Icons.Rounded.Dns)
        }
    }
}
