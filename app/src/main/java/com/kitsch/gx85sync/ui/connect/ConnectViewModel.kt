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

    init {
        viewModelScope.launch {
            container.cameraRepository.session.collect { session ->
                _state.update { it.copy(session = session) }
            }
        }
        viewModelScope.launch {
            val ip = container.settingsStore.cameraIp.first()
            val useAccCtrl = container.settingsStore.useAccCtrl.first()
            _state.update { it.copy(cameraIp = ip, useAccCtrl = useAccCtrl) }
            container.networkMonitor.startMonitoring(ip)
            refresh()
        }
    }

    fun refresh() {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val ip = container.settingsStore.cameraIp.first()
            val network = container.networkMonitor.refresh(ip)
            _state.update { it.copy(network = network, cameraIp = ip) }
            if (!network.connected) {
                container.cameraRepository.disconnect()
                _state.update {
                    it.copy(
                        loading = false,
                        camera = null,
                        session = SessionStatus(),
                        error = "未找到相机 Wi-Fi。请先在系统 Wi-Fi 中连接 GX85-xxxx（手机 IP 需要是 192.168.54.x）。",
                    )
                }
                return@launch
            }
            runCatching { container.cameraRepository.connect(ip) }
                .onSuccess { camera ->
                    val useAccCtrl = container.settingsStore.useAccCtrl.first()
                    _state.update { it.copy(useAccCtrl = useAccCtrl) }
                    if (useAccCtrl) {
                        val uuid = container.settingsStore.getOrCreateAccCtrlUuid()
                        container.cameraRepository.startOfficialSession(
                            camera = camera,
                            uuid = uuid,
                            name = Build.MODEL,
                        )
                    } else {
                        _state.update {
                            it.copy(
                                session = SessionStatus(
                                    phase = SessionPhase.SKIPPED,
                                    message = "已关闭官方 App 模式，按 DLNA 模式继续",
                                ),
                            )
                        }
                    }
                    _state.update { it.copy(loading = false, camera = camera, error = null) }
                }
                .onFailure { error ->
                    AppLog.e("Connect", "连接相机失败", error)
                    _state.update {
                        it.copy(
                            loading = false,
                            camera = null,
                            session = SessionStatus(),
                            error = error.message ?: "连接相机失败",
                        )
                    }
                }
        }
    }

    fun openWifiSettings() = container.networkMonitor.openWifiSettings()

    fun disconnect() {
        viewModelScope.launch {
            container.cameraRepository.disconnect()
            _state.update {
                it.copy(
                    camera = null,
                    session = SessionStatus(),
                    error = null,
                )
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
