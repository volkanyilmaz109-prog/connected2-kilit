package com.volkan.core.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import com.volkan.core.LockPolicy
import com.volkan.core.Sys
import com.volkan.core.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.ui.res.stringResource
import com.volkan.core.Commitments
import com.volkan.core.Core
import com.volkan.core.R

private enum class Screen { Setup, Locked, Dashboard }

@Composable
fun CoreApp(panel: @Composable (onLock: () -> Unit) -> Unit) {
    val ctx = LocalContext.current
    var hasPassword by remember { mutableStateOf(Vault.hasPassword(ctx)) }
    // Açık durum, sürecin kimliğiyle kaydedilir: ekran dönünce açık kalır, süreç öldürülüp
    // geri yüklenince (kimlik değişir) kilitli açılır.
    var unlockedIn by rememberSaveable { mutableStateOf<String?>(null) }
    val unlocked = unlockedIn == Sys.processToken
    fun setUnlocked(on: Boolean) { unlockedIn = if (on) Sys.processToken else null }

    // Uygulamadan çıkınca hemen kilitlen. Ekran dönmesi gibi yapılandırma değişimleri ve
    // uygulamanın kendi açtığı ekranlar (ayar, dosya seçici, paylaşım) kilitlemez: LockPolicy.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        val changing = ctx.findActivity()?.isChangingConfigurations == true
        if (LockPolicy.lockOnStop(changing, Sys.leave)) setUnlocked(false)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        val leave = Sys.leave ?: return@LifecycleEventEffect
        if (LockPolicy.lockOnStart(leave, SystemClock.elapsedRealtime())) {
            setUnlocked(false)
        }
    }
    // Geçici çıkış dönüşte biter. Yarı saydam ekranlar (paylaşım sayfası) ON_STOP üretmeyebilir;
    // bu yüzden ON_RESUME'da da temizlenir, sonraki gerçek çıkış kilitlesin.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { Sys.leave = null }

    // Süresi dolmuş gecikmeli istekler panel açılınca uygulanır (bildirim gelmez).
    LaunchedEffect(unlocked) {
        if (unlocked) {
            val applied = Commitments.applyDue(ctx)
            if (applied.isNotEmpty()) {
                Toast.makeText(ctx, "Yürürlüğe girdi: " + applied.joinToString(", "), Toast.LENGTH_LONG).show()
            }
        }
    }

    // Ekran yaşamından bağımsız işlerin (ör. içe aktarma) sonucu: panel açıkken göster.
    val pending = CoreNotices.pending
    LaunchedEffect(unlocked, pending) {
        if (unlocked && pending != null) {
            CoreNotices.take()?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
        }
    }

    val screen = when {
        !hasPassword -> Screen.Setup
        !unlocked -> Screen.Locked
        else -> Screen.Dashboard
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
            label = "screen",
        ) { s ->
            when (s) {
                Screen.Setup -> SetupScreen(onDone = { hasPassword = true; setUnlocked(true) })
                Screen.Locked -> LockScreen(onUnlock = { setUnlocked(true) })
                Screen.Dashboard -> panel { setUnlocked(false) }
            }
        }
    }
}

// ==================================================================== Kurulum

@Composable
private fun SetupScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var password by rememberSaveable { mutableStateOf(Vault.generate()) }
    var saved by rememberSaveable { mutableStateOf(false) }
    var delay by rememberSaveable { mutableLongStateOf(Commitments.DEFAULT_DELAY_MS) }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        IconBadge(Icons.Rounded.Key, MaterialTheme.colorScheme.primary, size = 64)
        Text("Ana şifreni oluştur", style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.core_setup_body, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SecretBox(password)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(
                onClick = { Sys.copySecret(ctx, password) },
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Kopyala")
            }
            OutlinedButton(
                onClick = { password = Vault.generate(); saved = false },
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Yenisini üret")
            }
        }

        CheckRow(saved, onChange = { saved = it }, text = "Şifreyi güvenli bir yere kaydettim")

        DelayPicker(selected = delay, onSelect = { delay = it })

        Button(
            onClick = {
                Commitments.setInitialDelay(ctx, delay)
                Vault.setPassword(ctx, password)
                Vault.setStrict(ctx, true)
                Vault.registerSuccess(ctx)
                onDone()
            },
            enabled = saved,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Şifreyi kaydet ve devam et") }
    }
}

@Composable
private fun SecretBox(password: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            password.chunked(4).joinToString("  "),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 30.sp,
            letterSpacing = 3.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
        )
    }
}

// ==================================================================== Kilit

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    val ctx = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lockMs by remember { mutableLongStateOf(Vault.lockoutRemainingMs(ctx)) }

    LaunchedEffect(lockMs > 0) {
        while (lockMs > 0) {
            delay(1000)
            lockMs = Vault.lockoutRemainingMs(ctx)
        }
    }

    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }

    // PBKDF2 (20 bin tur, gerekirse iki kez) arayüzü dondurmasın: arka planda doğrula.
    fun attempt() {
        if (checking || lockMs > 0 || input.isBlank()) return
        val typed = input
        checking = true
        scope.launch {
            val ok = withContext(Dispatchers.Default) { Vault.verify(ctx, typed) }
            checking = false
            if (ok) {
                Vault.registerSuccess(ctx)
                onUnlock()
            } else {
                Vault.registerFailure(ctx)
                lockMs = Vault.lockoutRemainingMs(ctx)
                error = "Şifre yanlış"
                input = ""
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Spacer(Modifier.height(48.dp))
        IconBadge(Icons.Rounded.Lock, MaterialTheme.colorScheme.primary, size = 88)
        Text(stringResource(R.string.core_locked_title, stringResource(R.string.app_name)), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            "Devam etmek için ana şifreni gir.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))

        val locked = lockMs > 0
        OutlinedTextField(
            value = input,
            onValueChange = { input = it; error = null },
            label = { Text("Ana şifre") },
            singleLine = true,
            enabled = !locked,
            isError = error != null,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(onDone = { attempt() }),
            supportingText = {
                when {
                    locked -> Text("Çok fazla yanlış deneme. ${(lockMs + 999) / 1000} sn bekle.")
                    error != null -> Text(error!!)
                }
            },
            trailingIcon = {
                Row {
                    IconButton(onClick = { Sys.pasteText(ctx)?.let { input = it; error = null } }) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Panodan yapıştır")
                    }
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (visible) "Şifreyi gizle" else "Şifreyi göster",
                        )
                    }
                }
            },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { attempt() },
            enabled = !locked && !checking && input.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            if (checking) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Denetleniyor…")
            } else {
                Icon(Icons.Rounded.LockOpen, contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Kilidi aç")
            }
        }
    }
}

// ==================================================================== Panel

@Composable
fun DashboardScaffold(
    tabs: List<TabSpec>,
    onLock: () -> Unit,
    content: @Composable ColumnScope.(tab: Int, state: PanelState) -> Unit,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val serviceOn = remember(tick) { Sys.isServiceEnabled(ctx) }
    var strict by remember(tick) { mutableStateOf(Vault.isStrict(ctx)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Sekme başına bir kaydırma durumu, geçiş animasyonunun dışında: sekme değişince konum kalsın.
    val scrolls = tabs.map { rememberScrollState() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { inner ->
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
            label = "tab",
            // Kenardan kenara düzende klavye içeriği kapatmasın (ör. hedef paket alanı).
            modifier = Modifier.padding(inner).consumeWindowInsets(inner).imePadding(),
        ) { t ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrolls[t])
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            tabs[t].label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    FilledTonalIconButton(onClick = onLock, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Lock, contentDescription = "Uygulamayı kilitle")
                    }
                }
                content(
                    t,
                    PanelState(
                        tick = tick,
                        serviceOn = serviceOn,
                        strict = strict,
                        setStrict = { on ->
                            if (on) {
                                strict = true
                                Vault.setStrict(ctx, true)
                                Commitments.cancel(ctx, Commitments.KIND_STRICT_OFF, "")
                            } else {
                                requestRelax(ctx, Commitments.KIND_STRICT_OFF, "", "Sıkı modu kapat")
                            }
                        },
                        lock = onLock,
                    ),
                )
            }
        }
    }
}

/** Ayarlar sekmesi: kurulum, sıkı mod, şifre, tanılama ([diagnostics]), güncelleme. */
@Composable
fun SettingsTab(state: PanelState, diagnostics: @Composable () -> Unit) {
    val tick = state.tick
    val serviceOn = state.serviceOn
    val strict = state.strict
    val onStrictChange = state.setStrict
    val onLock = state.lock
    val ctx = LocalContext.current
    val batteryOk = remember(tick) { Sys.isIgnoringBattery(ctx) }
    val adminOn = remember(tick) { Sys.isAdminActive(ctx) }
    var graceMs by remember(tick) { mutableStateOf(Vault.graceRemainingMs(ctx)) }
    var showNewPassword by remember { mutableStateOf(false) }

    SectionTitle("Kurulum")
    SectionCard {
        ChecklistRow(
            icon = Icons.Rounded.Accessibility,
            title = "Erişilebilirlik servisi",
            ok = serviceOn,
            detail = if (serviceOn) "Açık, arka planda çalışıyor" else "Kapalı, engelleme çalışmıyor",
            action = "Aç",
            onClick = { Sys.openAccessibility(ctx) },
        )
        RowDivider()
        ChecklistRow(
            icon = Icons.Rounded.BatteryChargingFull,
            title = "Pil kısıtlaması",
            ok = batteryOk,
            detail = if (batteryOk) "Kısıtlama yok" else "Sistem servisi durdurabilir",
            action = "Kaldır",
            onClick = { Sys.requestIgnoreBattery(ctx) },
        )
        RowDivider()
        ChecklistRow(
            icon = Icons.Rounded.RestartAlt,
            title = "Otomatik başlatma",
            ok = null,
            detail = "Xiaomi'de açık olmalı",
            action = "Kontrol et",
            onClick = { Sys.openAutostart(ctx) },
        )
        RowDivider()
        ChecklistRow(
            icon = Icons.Rounded.AdminPanelSettings,
            title = "Kısıtlı ayarlar",
            ok = if (serviceOn) true else null,
            detail = if (serviceOn) "İzin verilmiş" else "Servis gri ise ⋮ menüsünden izin ver",
            action = "Uygulama bilgisi",
            // Yalnızca kurulumda gerekir; servis açıkken uygulama bilgisi sıkı modda korunur.
            onClick = { if (!serviceOn) Sys.openAppInfo(ctx) },
        )
        RowDivider()
        ChecklistRow(
            icon = Icons.Rounded.Shield,
            title = "Cihaz yöneticisi",
            ok = adminOn,
            detail = if (adminOn) "Açık: uygulama yönetici yetkisi kaldırılmadan silinemez"
            else "Kapalı: uygulama ana ekrandan ya da ayarlardan silinebilir",
            action = "Aç",
            onClick = {
                if (!adminOn) Sys.openAddAdmin(ctx)
                else Toast.makeText(ctx, "Kapatmak için önce sıkı modda korumayı kısa süre kapat", Toast.LENGTH_LONG).show()
            },
        )
    }

    SectionTitle("Sıkı mod")
    StrictCard(
        strict = strict,
        graceMs = graceMs,
        onStrictChange = onStrictChange,
        onLockNow = { Vault.endGrace(ctx); onLock() },
        onUnguard = {
            requestRelax(ctx, Commitments.KIND_UNGUARD, "", "Korumayı ${Vault.GRACE_MS / 60_000} dk kapat", needsConfirm = true)
        },
    )

    SectionTitle("Bekleyen istekler")
    PendingCard(tick)

    SectionTitle("Taahhüt")
    SectionCard {
        DelayRow(tick)
        RowDivider()
        UninstallRow()
    }

    SectionTitle("Güçlendirme (ADB)")
    HardenCard(tick)

    SectionTitle("Şifre")
    SectionCard {
        ActionRow(Icons.Rounded.Key, "Yeni şifre oluştur", "Eski şifre hemen geçersiz olur") {
            showNewPassword = true
        }
    }

    SectionTitle("Tanılama")
    diagnostics()

    SectionTitle("Güncelleme")
    UpdateCard()

    Text(
        "Sürüm ${Core.config.versionName}",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )

    if (showNewPassword) NewPasswordDialog(onDismiss = { showNewPassword = false })
}

@Composable
private fun StrictCard(
    strict: Boolean,
    graceMs: Long,
    onStrictChange: (Boolean) -> Unit,
    onLockNow: () -> Unit,
    onUnguard: () -> Unit,
) {
    SectionCard {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = strict, onValueChange = onStrictChange, role = Role.Switch)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(Icons.Rounded.Shield, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Ayarları koru", style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.core_strict_body, stringResource(R.string.app_name)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = strict, onCheckedChange = null)
        }
        AnimatedVisibility(visible = strict && graceMs > 0) {
            Column {
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Koruma ${formatMs(graceMs)} daha kapalı",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onLockNow, modifier = Modifier.heightIn(min = 48.dp)) { Text("Şimdi kilitle") }
                }
            }
        }
        AnimatedVisibility(visible = strict && graceMs == 0L) {
            Column {
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.core_strict_hint, stringResource(R.string.app_name)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onUnguard, modifier = Modifier.heightIn(min = 48.dp)) { Text("Geçici kapat") }
                }
            }
        }
    }
}

@Composable
private fun NewPasswordDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var password by rememberSaveable { mutableStateOf(Vault.generate()) }
    var saved by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
        title = { Text("Yeni ana şifre") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SecretBox(password)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { Sys.copySecret(ctx, password) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Kopyala")
                    }
                    OutlinedButton(onClick = { password = Vault.generate(); saved = false }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Yenile")
                    }
                }
                CheckRow(saved, onChange = { saved = it }, text = "Kaydettim")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    Vault.setPassword(ctx, password)
                    Toast.makeText(ctx, "Şifre değiştirildi", Toast.LENGTH_SHORT).show()
                    onDismiss()
                },
                enabled = saved,
            ) { Text("Değiştir") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}


/** Panelde bir sekme: alttaki gezinme çubuğundaki ad ve simge. */
data class TabSpec(val label: String, val icon: ImageVector)

/** Sekmelere verilen ortak durum: saniyelik sayaç, servis ve sıkı mod. */
class PanelState(
    val tick: Int,
    val serviceOn: Boolean,
    val strict: Boolean,
    val setStrict: (Boolean) -> Unit,
    val lock: () -> Unit,
)

/** Ekran yaşamından bağımsız işlerin sonucu (Toast); panel açıkken gösterilir. */
object CoreNotices {
    var pending by mutableStateOf<String?>(null)
        private set

    fun post(message: String) {
        pending = message
    }

    fun take(): String? = pending.also { pending = null }
}
