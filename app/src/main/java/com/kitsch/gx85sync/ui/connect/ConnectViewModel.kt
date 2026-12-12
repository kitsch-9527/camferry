package com.kitsch.gx85sync.ui.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kitsch.gx85sync.core.AppContainer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ConnectViewModel(private val container: AppContainer) : ViewModel() {
    val network = container.networkMonitor.state

    init {
        viewModelScope.launch {
            container.settingsStore.selectedPlugin.collectLatest { id ->
                if (id.isBlank()) return@collectLatest
                val profile = runCatching { container.components.profile(id) }.getOrNull()
                    ?: return@collectLatest
                container.settingsStore.address(profile).collect { address ->
                    val host = profile.networkHost(address).orEmpty()
                    if (network.value.cameraIp != host || !container.networkMonitor.monitoring)
                        container.networkMonitor.startMonitoring(host)
                }
            }
        }
    }

    fun openWifiSettings() = container.networkMonitor.openWifiSettings()
}
