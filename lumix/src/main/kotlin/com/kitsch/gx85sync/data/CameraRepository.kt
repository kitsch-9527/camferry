package com.kitsch.gx85sync.data

import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.net.Http
import com.kitsch.gx85sync.net.SsdpClient
import com.kitsch.gx85sync.protocol.AccCtrlResponse
import com.kitsch.gx85sync.protocol.BrowseResult
import com.kitsch.gx85sync.protocol.CamCgiClient
import com.kitsch.gx85sync.protocol.CameraHttpException
import com.kitsch.gx85sync.protocol.CameraInfo
import com.kitsch.gx85sync.protocol.CameraNotFoundException
import com.kitsch.gx85sync.protocol.DescriptionParser
import com.kitsch.gx85sync.protocol.DlnaClient
import com.kitsch.gx85sync.protocol.Gx85Defaults
import com.kitsch.gx85sync.protocol.NoCameraNetworkException
import com.kitsch.gx85sync.protocol.PlaybackRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class CameraLink(val connected: Boolean, val bssid: String?)

class CameraRepository(
    private val network: (String) -> CameraLink,
    ssdpClient: SsdpClient,
    private val descriptionParser: DescriptionParser,
    private val dlnaClient: DlnaClient,
    private val http: OkHttpClient,
    private val discover: (String) -> com.kitsch.gx85sync.net.SsdpResult? = { ssdpClient.discover(it) },
    private val camCgiClient: CamCgiClient = CamCgiClient(http),
) {
    private val _camera = MutableStateFlow<CameraInfo?>(null)
    val camera: StateFlow<CameraInfo?> = _camera.asStateFlow()

    private val _session = MutableStateFlow(SessionStatus())
    val session: StateFlow<SessionStatus> = _session.asStateFlow()

    private var sessionActive = false
    private var sessionUuid: String? = null

    suspend fun connect(cameraIp: String): CameraInfo = withContext(Dispatchers.IO) {
        releaseSession()
        val network = network(cameraIp)
        if (!network.connected) {
            throw NoCameraNetworkException(
                "未找到相机 Wi-Fi（手机 IP 需要是 192.168.54.x）。请先连接 GX85-xxxx 热点。",
            )
        }

        val ssdp = runCatching { discover(cameraIp) }
            .onFailure { AppLog.w("Camera", "SSDP 失败: ${it.message}") }
            .getOrNull()

        val candidates = linkedSetOf<String>()
        ssdp?.location?.let { candidates.add(it) }
        network.bssid
            ?.replace(":", "")
            ?.uppercase()
            ?.takeIf { it.length == 12 }
            ?.let { mac ->
                candidates.add(
                    "http://$cameraIp:${Gx85Defaults.DLNA_PORT}/$mac/Server0/ddd",
                )
            }
        candidates.add(
            "http://$cameraIp:${Gx85Defaults.DLNA_PORT}${Gx85Defaults.FALLBACK_DESC_PATH}",
        )
        candidates.add(
            "http://$cameraIp:${Gx85Defaults.DLNA_PORT}/Server0/ddd",
        )

        for (url in candidates) {
            AppLog.d("Camera", "获取描述: $url")
            val xml = runCatching { httpGet(url) }
                .onFailure { AppLog.w("Camera", "描述请求失败 $url: ${it.message}") }
                .getOrNull()
                ?: continue
            val info = runCatching { descriptionParser.parse(xml, url) }
                .onFailure { AppLog.w("Camera", "描述解析失败 $url: ${it.message}") }
                .getOrNull()
                ?: continue
            _camera.value = info
            AppLog.d(
                "Camera",
                "已连接 ${info.displayName} fw=${info.firmware} category=${info.camCategory}",
            )
            return@withContext info
        }

        throw CameraNotFoundException(
            "无法获取相机描述文档。请确认相机 Wi-Fi 已连接、型号受支持，然后重试。",
        )
    }

    /**
     * Simulates the official Image App access-control handshake.
     * The camera may display a confirmation dialog; we poll until it is accepted.
     */
    suspend fun startOfficialSession(
        camera: CameraInfo,
        uuid: String,
        name: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val camCgiUrl = camCgiUrl(camera)
        if (sessionActive) {
            val oldUuid = sessionUuid
            if (!oldUuid.isNullOrBlank()) {
                runCatching { camCgiClient.release(camCgiUrl, oldUuid) }
            }
            sessionActive = false
            sessionUuid = null
        }

        _session.value = SessionStatus(
            phase = SessionPhase.REQUESTING,
            message = "正在请求相机访问权限…",
        )
        val first = try {
            camCgiClient.requestAccess(camCgiUrl, uuid, name)
        } catch (error: Exception) {
            failSession("请求相机访问权限失败：${error.message}")
            return@withContext false
        }
        AppLog.d(
            "AccCtrl",
            "req_acc -> ${first.result.ifBlank { first.raw.take(80) }} raw=${first.raw.take(240)}",
        )

        if (first.result in setOf("err_non_support", "err_unsuitable_app")) {
            _session.value = SessionStatus(
                phase = SessionPhase.SKIPPED,
                message = "相机不支持 accctrl（可能已在 Playback on TV / DLNA 模式），按 DLNA 模式继续",
            )
            return@withContext false
        }
        if (!first.isOk && !first.isPending) {
            failSession(accCtrlErrorMessage(first))
            return@withContext false
        }

        var response = first
        if (response.isPending) {
            _session.value = SessionStatus(
                phase = SessionPhase.WAITING_CONFIRM,
                message = "请在相机屏幕上按“允许/OK”确认连接",
                usecase = response.usecase,
            )
            var elapsed = 0
            while (response.isPending && elapsed < 60) {
                delay(1000)
                response = try {
                    camCgiClient.requestAccess(camCgiUrl, uuid, name)
                } catch (error: Exception) {
                    failSession("等待相机确认时出错：${error.message}")
                    return@withContext false
                }
                elapsed++
            }
            AppLog.d("AccCtrl", "after wait -> ${response.result} raw=${response.raw.take(240)}")
        }

        if (!response.isOk) {
            if (response.result in setOf("err_non_support", "err_unsuitable_app")) {
                _session.value = SessionStatus(
                    phase = SessionPhase.SKIPPED,
                    message = "相机不支持 accctrl，按 DLNA 模式继续",
                )
            } else {
                failSession(
                    if (response.isPending) {
                        "等待相机确认超时。请在相机屏幕上按“允许/OK”后重试。"
                    } else {
                        accCtrlErrorMessage(response)
                    },
                )
            }
            return@withContext false
        }

        sessionActive = true
        sessionUuid = uuid
        _session.value = SessionStatus(
            phase = SessionPhase.READY,
            message = "官方 App 模式已连接",
            usecase = response.usecase,
        )
        AppLog.d("AccCtrl", "access granted, usecase=${response.usecase} mode=${response.accessMode}")

        val play = runCatching { camCgiClient.playMode(camCgiUrl) }.getOrNull()
        AppLog.d("AccCtrl", "playmode -> ${play?.result}")
        if (play?.isOk == true) {
            _session.value = SessionStatus(
                phase = SessionPhase.READY,
                message = "官方 App 模式已连接，已切到回放",
                usecase = response.usecase,
            )
        }
        true
    }

    suspend fun probeTotalMatches(): Int = withCameraBrowseRetry { current ->
        dlnaClient.probeTotalMatches(current.cdsControlUrl)
    }

    suspend fun browseLatestPage(
        page: Int,
        pageSize: Int = com.kitsch.gx85sync.protocol.CameraPaging.DEFAULT_PAGE_SIZE,
        knownTotal: Int? = null,
    ): com.kitsch.gx85sync.protocol.CameraPageResult = withCameraBrowseRetry { current ->
        dlnaClient.browseLatestPage(
            controlUrl = current.cdsControlUrl,
            page = page,
            pageSize = pageSize,
            knownTotal = knownTotal,
        )
    }

    suspend fun browseAll(): BrowseResult = withCameraBrowseRetry { current ->
        dlnaClient.browseAll(current.cdsControlUrl)
    }

    private suspend fun <T> withCameraBrowseRetry(
        block: suspend (CameraInfo) -> T,
    ): T = withContext(Dispatchers.IO) {
        val current = _camera.value
            ?: throw CameraNotFoundException("相机未连接，请先回到连接页检测相机")
        val network = network(current.host)
        if (!network.connected) {
            throw NoCameraNetworkException("相机 Wi-Fi 已断开，请重新连接 GX85-xxxx 热点")
        }

        try {
            return@withContext block(current)
        } catch (firstError: PlaybackRequiredException) {
            AppLog.w("Camera", "Browse 返回 701，尝试 playmode")
            val play = runCatching { camCgiClient.playMode(camCgiUrl(current)) }.getOrNull()
            AppLog.d("Camera", "playmode -> ${play?.result}")
            if (play?.isOk == true) {
                delay(800)
                try {
                    return@withContext block(current)
                } catch (error: PlaybackRequiredException) {
                    AppLog.w("Camera", "playmode 后 Browse 仍 701")
                }
            }

            if (sessionActive) {
                AppLog.w("Camera", "释放 accctrl 会话后重试 Browse")
                val uuid = sessionUuid
                if (!uuid.isNullOrBlank()) {
                    runCatching { camCgiClient.release(camCgiUrl(current), uuid) }
                        .onFailure { AppLog.w("Camera", "req_acc_can 失败: ${it.message}") }
                }
                sessionActive = false
                sessionUuid = null
                _session.value = SessionStatus(
                    phase = SessionPhase.SKIPPED,
                    message = "已释放 accctrl，按 DLNA 回放模式继续",
                )
                delay(1000)
                return@withContext block(current)
            }
            throw firstError
        }
    }

    suspend fun releaseSession() {
        val current = _camera.value
        val uuid = sessionUuid
        if (sessionActive && current != null && !uuid.isNullOrBlank()) {
            runCatching { camCgiClient.release(camCgiUrl(current), uuid) }
                .onSuccess { AppLog.d("AccCtrl", "req_acc_can -> ${it.result}") }
                .onFailure { AppLog.w("AccCtrl", "req_acc_can 失败: ${it.message}") }
        }
        sessionActive = false
        sessionUuid = null
        _session.value = SessionStatus()
    }

    suspend fun disconnect() {
        releaseSession()
        _camera.value = null
    }

    private fun failSession(message: String) {
        AppLog.w("AccCtrl", message)
        sessionActive = false
        sessionUuid = null
        _session.value = SessionStatus(
            phase = SessionPhase.FAILED,
            message = message,
        )
    }

    private fun accCtrlErrorMessage(response: AccCtrlResponse): String = when (response.result) {
        "err_others_requesting" -> "相机被其他设备占用，请关闭官方 Image App / ConnectSync 后重试"
        "err_user_refused" -> "相机拒绝了连接请求"
        "err_non_support" -> "相机当前模式不支持访问控制（可能已在 Playback on TV 模式）"
        "err_unsuitable_app" -> "相机不接受 accctrl（可能已在 Playback on TV 模式）"
        "err_reject" -> "相机拒绝了请求（err_reject）"
        "err_param" -> "accctrl 参数错误（err_param）"
        "err_busy" -> "相机忙（err_busy），请稍后重试"
        else -> "相机返回: ${response.result.ifBlank { response.raw.take(120) }}"
    }

    private fun camCgiUrl(camera: CameraInfo): String = "http://${camera.host}/cam.cgi"

    private fun httpGet(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA_APP)
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw CameraHttpException(response.code, "GET $url -> HTTP ${response.code}")
            }
            return response.body?.string().orEmpty()
        }
    }
}
