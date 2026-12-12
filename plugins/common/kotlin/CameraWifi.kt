package dev.camferry.network

import android.net.*
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Called on the provider worker. Camera Wi-Fi may be secondary to cellular data. */
internal fun ConnectivityManager.cameraWifi(address: InetAddress): Network? {
    fun LinkProperties.reachesCamera() =
        routes.any { it.destination.prefixLength > 0 && it.matches(address) }

    activeNetwork?.let {
        if (
            getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                getLinkProperties(it)?.reachesCamera() == true
        )
            return it
    }
    val result = AtomicReference<Network>()
    val ready = CountDownLatch(1)
    val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                if (properties.reachesCamera() && result.compareAndSet(null, network))
                    ready.countDown()
            }
        }
    val request =
        NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
    registerNetworkCallback(request, callback)
    return try {
        ready.await(1500, TimeUnit.MILLISECONDS)
        result.get()
    } finally {
        unregisterNetworkCallback(callback)
    }
}
