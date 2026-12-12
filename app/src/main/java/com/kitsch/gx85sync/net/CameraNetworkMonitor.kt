package com.kitsch.gx85sync.net

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import com.kitsch.gx85sync.core.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

data class CameraNetworkState(
    val connected: Boolean = false,
    val phoneIp: String? = null,
    val cameraIp: String = "",
    val interfaceName: String? = null,
    val network: Network? = null,
)

class CameraNetworkMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(CameraNetworkState())
    val state: StateFlow<CameraNetworkState> = _state.asStateFlow()
    private var callback: ConnectivityManager.NetworkCallback? = null
    val monitoring get() = callback != null
    @Volatile private var monitoredCameraIp: String = ""

    private val wifiNetworks = java.util.concurrent.CopyOnWriteArraySet<Network>()
    @Synchronized fun refresh(cameraIp: String = monitoredCameraIp): CameraNetworkState {
        monitoredCameraIp = cameraIp
        val network = findCameraNetwork(cameraIp)
        val linkProperties = network?.let { connectivityManager.getLinkProperties(it) }
        val phoneIp = linkProperties?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address }
            ?.address
            ?.hostAddress
        val newState = CameraNetworkState(
            connected = network != null,
            phoneIp = phoneIp,
            cameraIp = cameraIp,
            interfaceName = linkProperties?.interfaceName,
            network = network,
        )
        if (_state.value == newState) return newState
        _state.value = newState
        AppLog.d(
            "Network",
            "connected=${newState.connected} phoneIp=$phoneIp camera=$cameraIp",
        )
        return newState
    }

    private fun findCameraNetwork(cameraIp: String): Network? {
        val octets = cameraIp.split('.').map { it.toIntOrNull() ?: return null }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return null
        val address = java.net.InetAddress.getByAddress(octets.map { it.toByte() }.toByteArray())
        return (wifiNetworks + listOfNotNull(connectivityManager.activeNetwork)).firstOrNull { network ->
            val capabilities = connectivityManager.getNetworkCapabilities(network)
                ?: return@firstOrNull false
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return@firstOrNull false
            }
            val linkProperties = connectivityManager.getLinkProperties(network)
                ?: return@firstOrNull false
            linkProperties.routes.any { route ->
                route.destination.prefixLength > 0 && route.matches(address)
            }
        }
    }

    @Synchronized fun startMonitoring(cameraIp: String) {
        stopMonitoring()
        monitoredCameraIp = cameraIp
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                wifiNetworks.add(network)
                refresh(monitoredCameraIp)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                refresh(monitoredCameraIp)
            }

            override fun onLost(network: Network) {
                wifiNetworks.remove(network)
                refresh(monitoredCameraIp)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                refresh(monitoredCameraIp)
            }
        }
        runCatching { connectivityManager.registerNetworkCallback(request, networkCallback) }
            .onSuccess { callback = networkCallback }
            .onFailure { AppLog.w("Network", "注册网络回调失败: ${it.message}") }
        refresh(cameraIp)
    }

    @Synchronized fun stopMonitoring() {
        callback?.let { connectivityManager.unregisterNetworkCallback(it) }
        callback = null
        wifiNetworks.clear()
    }

    fun openWifiSettings() {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
            .onFailure { AppLog.w("Network", "打开 Wi-Fi 设置失败: ${it.message}") }
    }
}
