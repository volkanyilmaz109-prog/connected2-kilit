package com.volkan.c2mblocker.ui

import com.volkan.core.ui.*
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.volkan.c2mblocker.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Özel DNS sunucusu ve VPN durumu. */
internal data class NetState(val privateDnsHost: String?, val vpn: Boolean)

/**
 * Ağ durumunu arayüz iş parçacığında her saniye sorgulamak yerine: sistemin ağ değişimi
 * bildirimini dinle (Özel DNS ve VPN değişince gelir), arada en sık 5 sn'de bir arka planda
 * yeniden oku. İlk değer gelene kadar null.
 */
@Composable
internal fun rememberNetState(): State<NetState?> {
    val ctx = LocalContext.current.applicationContext
    return produceState<NetState?>(initialValue = null) {
        val changed = Channel<Unit>(Channel.CONFLATED)
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { changed.trySend(Unit) }
            override fun onLost(network: Network) { changed.trySend(Unit) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { changed.trySend(Unit) }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { changed.trySend(Unit) }
        }
        val registered = runCatching { cm?.registerDefaultNetworkCallback(callback) }.isSuccess && cm != null
        try {
            while (true) {
                value = withContext(Dispatchers.IO) { read(ctx) }
                withTimeoutOrNull(POLL_MS) { changed.receive() }
            }
        } finally {
            if (registered) runCatching { cm?.unregisterNetworkCallback(callback) }
        }
    }
}

private const val POLL_MS = 5_000L

private fun read(ctx: Context) = NetState(Net.privateDnsHost(ctx), Net.vpnActive(ctx))
