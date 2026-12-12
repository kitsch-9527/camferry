package com.kitsch.gx85sync.ui.connect

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.data.SessionPhase
import com.kitsch.gx85sync.data.SessionStatus
import com.kitsch.gx85sync.net.CameraNetworkState
import com.kitsch.gx85sync.protocol.CameraInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException

data class ConnectUiState(
    val loading: Boolean = false,
    val network: CameraNetworkState = CameraNetworkState(),
    val camera: CameraInfo? = null,
    val error: String? = null,
    val cameraIp: String = "192.168.54.1",
    val session: SessionStatus = SessionStatus(),
    val useAccCtrl: Boolean = true,
) {
    val canOpenAlbum: Boolean
        get() = camera != null && (
            !useAccCtrl ||
                session.phase == SessionPhase.READY ||
                session.phase == SessionPhase.SKIPPED
            )
}

class ConnectViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    private var connection: Job? = null
    private var manualDisconnect = false

    init {
        viewModelScope.launch {
            container.cameraRepository.camera.collect { camera -> _state.update { it.copy(camera = camera) } }
        }
        viewModelScope.launch {
            container.cameraRepository.session.collect { session ->
                _state.update { it.copy(session = session) }
            }
        }
        viewModelScope.launch {
            container.settingsStore.selectedPlugin.collect { id ->
                if (id != com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN) {
                    connection?.cancel()
                    _state.update { it.copy(camera = null, loading = false, session = SessionStatus(), error = null) }
                }
            }
        }
        viewModelScope.launch {
            container.settingsStore.cameraIp.collect { ip ->
                container.networkMonitor.startMonitoring(ip)
            }
        }
        viewModelScope.launch {
            container.networkMonitor.state.collect { link ->
                val old = _state.value.network
                _state.update { it.copy(network = link, cameraIp = link.cameraIp) }
                if (!link.connected) {
                    connection?.cancel()
                    _state.update { it.copy(camera = null, loading = false, session = SessionStatus(),
                        error = "请连接相机所在的 Wi-Fi，连接后将自动检测") }
                    container.cameraRepository.disconnect()
                } else if (!manualDisconnect && (link.network != old.network || link.cameraIp != old.cameraIp)) {
                    refresh()
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(15_000)
                val state = _state.value
                if (!container.visible || !state.canOpenAlbum || !state.network.connected ||
                    container.downloadRepository.busy || state.loading || manualDisconnect) continue
                try {
                    val count = container.cameraRepository.probeTotalMatches()
                    AppLog.d("Session", "相机会话正常，共 $count 项")
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) {
                    AppLog.w("Session", "相机会话无响应，正在重新连接")
                    if (container.visible && !manualDisconnect && !container.downloadRepository.busy) refresh()
                }
            }
        }
    }

    fun refresh() {
        if (container.downloadRepository.busy && _state.value.camera != null) return
        manualDisconnect = false
        connection?.cancel()
        connection = viewModelScope.launch {
            if (container.settingsStore.selectedPlugin.first() != com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN) return@launch
            val link = container.networkMonitor.state.value
            if (!link.connected) {
                container.networkMonitor.refresh(link.cameraIp)
                return@launch
            }
            _state.update { it.copy(loading = true, error = null, camera = null) }
            try {
                val official = container.settingsStore.useAccCtrl.first()
                val camera = container.cameraRepository.connect(link.cameraIp, official)
                if (!isActive || link.network != container.networkMonitor.state.value.network) return@launch
                _state.update { it.copy(loading = false, camera = camera, useAccCtrl = official,
                    session = if (official) container.cameraRepository.session.value else
                        SessionStatus(SessionPhase.SKIPPED, "仅浏览相机相册")) }
                container.cameraRepository.active?.let { container.downloadRepository.recover(it) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                AppLog.e("Connect", "连接相机失败", error)
                _state.update { it.copy(loading = false, camera = null, error = error.message ?: "连接失败") }
            }
        }
    }

    fun openWifiSettings() = container.networkMonitor.openWifiSettings()

    fun disconnect() {
        if (container.downloadRepository.busy) {
            _state.update { it.copy(error = "请等待传输结束再断开") }
            return
        }
        manualDisconnect = true
        connection?.cancel()
        viewModelScope.launch {
            container.cameraRepository.disconnect()
            _state.update { it.copy(camera = null, loading = false, session = SessionStatus(), error = null) }
        }
    }

    fun clearError() { _state.update { it.copy(error = null) } }
}
