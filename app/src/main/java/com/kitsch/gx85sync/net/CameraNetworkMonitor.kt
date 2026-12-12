package com.kitsch.gx85sync.net

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.provider.Settings
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.protocol.Gx85Defaults
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

data class CameraNetworkState(
    val connected: Boolean = false,
    val ssid: String? = null,
    val bssid: String? = null,
    val phoneIp: String? = null,
    val cameraIp: String = Gx85Defaults.CAMERA_IP,
    val interfaceName: String? = null,
    val network: Network? = null,
)

class CameraNetworkMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)
    private val wifiManager = appContext.getSystemService(WifiManager::class.java)
    private val _state = MutableStateFlow(CameraNetworkState())
    val state: StateFlow<CameraNetworkState> = _state.asStateFlow()
    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var monitoredCameraIp: String = Gx85Defaults.CAMERA_IP

    @Suppress("DEPRECATION")
    @Synchronized fun refresh(cameraIp: String = monitoredCameraIp): CameraNetworkState {
        monitoredCameraIp = cameraIp
        val network = findCameraNetwork(cameraIp)
        val linkProperties = network?.let { connectivityManager.getLinkProperties(it) }
        val phoneIp = linkProperties?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address }
            ?.address
            ?.hostAddress
        val wifiInfo = runCatching { wifiManager.connectionInfo }.getOrNull()
        val ssid = wifiInfo?.ssid
            ?.trim('"')
            ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" && it != "0x" }
        val bssid = wifiInfo?.bssid
            ?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
        runCatching { connectivityManager.bindProcessToNetwork(network) }
            .onFailure { AppLog.w("Network", "绑定网络失败: ${it.message}") }
        val newState = CameraNetworkState(
            connected = network != null,
            ssid = ssid.takeIf { network != null },
            bssid = bssid,
            phoneIp = phoneIp,
            cameraIp = cameraIp,
            interfaceName = linkProperties?.interfaceName,
            network = network,
        )
        _state.value = newState
        AppLog.d(
            "Network",
            "connected=${newState.connected} ssid=$ssid phoneIp=$phoneIp camera=$cameraIp bssid=$bssid",
        )
        return newState
    }

    private fun findCameraNetwork(cameraIp: String): Network? {
        val octets = cameraIp.split('.').map { it.toIntOrNull() ?: return null }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return null
        val address = java.net.InetAddress.getByAddress(octets.map { it.toByte() }.toByteArray())
        return connectivityManager.allNetworks.firstOrNull { network ->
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

    fun startMonitoring(cameraIp: String) {
        stopMonitoring()
        monitoredCameraIp = cameraIp
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refresh(monitoredCameraIp)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                refresh(monitoredCameraIp)
            }

            override fun onLost(network: Network) {
                refresh(monitoredCameraIp)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                refresh(monitoredCameraIp)
            }
        }
        callback = networkCallback
        runCatching { connectivityManager.registerNetworkCallback(request, networkCallback) }
            .onFailure { AppLog.w("Network", "注册网络回调失败: ${it.message}") }
        refresh(cameraIp)
    }

    fun stopMonitoring() {
        callback?.let { connectivityManager.unregisterNetworkCallback(it) }
        callback = null
    }

    fun openWifiSettings() {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
            .onFailure { AppLog.w("Network", "打开 Wi-Fi 设置失败: ${it.message}") }
    }

    fun isWifiEnabled(): Boolean =
        runCatching { wifiManager.isWifiEnabled }.getOrDefault(false)
}
