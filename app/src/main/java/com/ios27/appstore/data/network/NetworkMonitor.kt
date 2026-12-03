package com.ios27.appstore.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Active physical/routed network transport for download policy & offline gating. */
enum class ActiveNetworkTransport {
    NONE,
    WIFI,
    CELLULAR,
    OTHER
}

/**
 * Thread-safe tracker of currently valid internet-capable physical networks.
 *
 * Removing a key immediately on `onLost` avoids Android's ConnectivityManager race where
 * `cm.activeNetwork` still returns the lost network during the callback.
 */
internal class ValidNetworkTracker<K : Any> {

    private val active = ConcurrentHashMap<K, ActiveNetworkTransport>()

    @Synchronized
    fun onNetworkUpdated(key: K, transport: ActiveNetworkTransport): Pair<Boolean, ActiveNetworkTransport> {
        if (transport == ActiveNetworkTransport.NONE) {
            active.remove(key)
        } else {
            active[key] = transport
        }
        return snapshot()
    }

    @Synchronized
    fun onNetworkLost(key: K): Pair<Boolean, ActiveNetworkTransport> {
        active.remove(key)
        return snapshot()
    }

    @Synchronized
    fun replaceAll(entries: Map<K, ActiveNetworkTransport>): Pair<Boolean, ActiveNetworkTransport> {
        active.clear()
        for ((key, transport) in entries) {
            if (transport != ActiveNetworkTransport.NONE) {
                active[key] = transport
            }
        }
        return snapshot()
    }

    @Synchronized
    fun clear(): Pair<Boolean, ActiveNetworkTransport> {
        active.clear()
        return false to ActiveNetworkTransport.NONE
    }

    @Synchronized
    fun snapshot(): Pair<Boolean, ActiveNetworkTransport> {
        if (active.isEmpty()) {
            return false to ActiveNetworkTransport.NONE
        }
        var best = ActiveNetworkTransport.NONE
        for (transport in active.values) {
            best = when {
                transport == ActiveNetworkTransport.WIFI -> return true to ActiveNetworkTransport.WIFI
                transport == ActiveNetworkTransport.CELLULAR && best != ActiveNetworkTransport.WIFI ->
                    ActiveNetworkTransport.CELLULAR
                transport == ActiveNetworkTransport.OTHER && best == ActiveNetworkTransport.NONE ->
                    ActiveNetworkTransport.OTHER
                else -> best
            }
        }
        return (best != ActiveNetworkTransport.NONE) to best
    }
}

/**
 * Process-wide reactive connectivity monitor backed by [ConnectivityManager].
 *
 * Intentionally ignores `NET_CAPABILITY_VALIDATED` so devices running Private DNS
 * or local VPN ad-blockers (e.g. AdGuard) are never falsely treated as offline.
 */
object NetworkMonitor {

    private val initialized = AtomicBoolean(false)
    private val networkTracker = ValidNetworkTracker<Network>()

    @Volatile
    private var connectivityManager: ConnectivityManager? = null

    @Volatile
    internal var testStateOverride: Pair<Boolean, ActiveNetworkTransport>? = null

    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _activeTransport = MutableStateFlow(ActiveNetworkTransport.OTHER)
    val activeTransport: StateFlow<ActiveNetworkTransport> = _activeTransport.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (testStateOverride != null) return
            val caps = runCatching { connectivityManager?.getNetworkCapabilities(network) }.getOrNull()
            val transport = if (caps != null) {
                classifyPhysicalCapabilities(caps)
            } else {
                // Keep transiently online until the immediate onCapabilitiesChanged callback arrives.
                ActiveNetworkTransport.OTHER
            }
            val (online, best) = networkTracker.onNetworkUpdated(network, transport)
            publish(online, best)
        }

        override fun onLost(network: Network) {
            if (testStateOverride != null) return
            // Immediately drop the lost network without reading potentially stale cm.activeNetwork.
            val (online, best) = networkTracker.onNetworkLost(network)
            publish(online, best)
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            if (testStateOverride != null) return
            val transport = classifyPhysicalCapabilities(networkCapabilities)
            val (online, best) = networkTracker.onNetworkUpdated(network, transport)
            publish(online, best)
        }

        override fun onUnavailable() {
            if (testStateOverride != null) return
            val (online, best) = networkTracker.clear()
            publish(online, best)
        }
    }

    /** Initializes ConnectivityManager listener idempotently and populates initial state. */
    fun init(context: Context) {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            connectivityManager = cm
        }
        refreshNow()
        if (cm != null && initialized.compareAndSet(false, true)) {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            runCatching { cm.registerNetworkCallback(request, networkCallback) }
                .onFailure {
                    runCatching { cm.registerDefaultNetworkCallback(networkCallback) }
                }
        }
    }

    /** Re-evaluates active connectivity synchronously and returns whether internet is reachable. */
    fun refreshNow(): Boolean {
        testStateOverride?.let { (online, transport) ->
            val effectiveOnline = online && transport != ActiveNetworkTransport.NONE
            publish(effectiveOnline, if (effectiveOnline) transport else ActiveNetworkTransport.NONE)
            return effectiveOnline
        }
        val cm = connectivityManager ?: return _isOnline.value
        val discovered = runCatching { snapshotNetworks(cm) }.getOrElse { emptyMap() }
        val (online, best) = networkTracker.replaceAll(discovered)
        publish(online, best)
        return online
    }

    internal fun evaluateTransport(
        hasActiveNetwork: Boolean,
        hasInternetCapability: Boolean,
        hasWifi: Boolean,
        hasEthernet: Boolean,
        hasCellular: Boolean,
        hasVpn: Boolean
    ): Pair<Boolean, ActiveNetworkTransport> {
        if (!hasActiveNetwork || !hasInternetCapability) {
            return false to ActiveNetworkTransport.NONE
        }
        val transport = when {
            hasWifi || hasEthernet -> ActiveNetworkTransport.WIFI
            hasCellular -> ActiveNetworkTransport.CELLULAR
            hasVpn -> ActiveNetworkTransport.OTHER
            else -> ActiveNetworkTransport.NONE
        }
        return (transport != ActiveNetworkTransport.NONE) to transport
    }

    private fun classifyPhysicalCapabilities(caps: NetworkCapabilities?): ActiveNetworkTransport {
        if (caps == null) return ActiveNetworkTransport.NONE
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return ActiveNetworkTransport.NONE
        }
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            return ActiveNetworkTransport.NONE
        }
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ActiveNetworkTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ActiveNetworkTransport.CELLULAR
            else -> ActiveNetworkTransport.OTHER
        }
    }

    @Suppress("DEPRECATION")
    private fun snapshotNetworks(cm: ConnectivityManager): Map<Network, ActiveNetworkTransport> {
        val discovered = HashMap<Network, ActiveNetworkTransport>()
        runCatching {
            for (network in cm.allNetworks) {
                val nCaps = cm.getNetworkCapabilities(network) ?: continue
                val transport = classifyPhysicalCapabilities(nCaps)
                if (transport != ActiveNetworkTransport.NONE) {
                    discovered[network] = transport
                }
            }
        }
        if (discovered.isEmpty()) {
            val active = cm.activeNetwork
            val caps = if (active != null) cm.getNetworkCapabilities(active) else null
            if (active != null && caps != null) {
                val physical = classifyPhysicalCapabilities(caps)
                if (physical != ActiveNetworkTransport.NONE) {
                    discovered[active] = physical
                } else if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    // Fallback if a VPN network carries explicit underlying physical transport flags
                    // while allNetworks() returned empty; never treat bare TRANSPORT_VPN as online.
                    val fallbackTransport = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ActiveNetworkTransport.WIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ActiveNetworkTransport.CELLULAR
                        else -> ActiveNetworkTransport.NONE
                    }
                    if (fallbackTransport != ActiveNetworkTransport.NONE) {
                        discovered[active] = fallbackTransport
                    }
                }
            }
        }
        return discovered
    }

    private fun publish(online: Boolean, transport: ActiveNetworkTransport) {
        if (_isOnline.value != online) {
            _isOnline.value = online
        }
        if (_activeTransport.value != transport) {
            _activeTransport.value = transport
        }
    }

    internal fun resetForTesting() {
        testStateOverride = null
        initialized.set(false)
        connectivityManager = null
        networkTracker.clear()
        publish(true, ActiveNetworkTransport.OTHER)
    }
}
