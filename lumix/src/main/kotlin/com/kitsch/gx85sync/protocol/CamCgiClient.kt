package com.kitsch.gx85sync.protocol

import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

data class AccCtrlResponse(
    val raw: String,
    val tokens: List<String>,
) {
    val result: String
        get() = tokens.firstOrNull()?.trim()?.lowercase().orEmpty()

    val isOk: Boolean
        get() = result in setOf("ok", "upload_bt", "transfer")

    val isPending: Boolean
        get() = result == "ok_under_research" || result == "ok_under_research_no_msg"

    val sessionId: String?
        get() = tokens.getOrNull(4)?.trim()?.takeIf { isOk && it.length in 1..256 && it.all { c -> c in '!'..'~' } }

    val cameraSsid: String?
        get() = tokens.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }

    val usecase: String?
        get() = tokens.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }

    val accessMode: String?
        get() = tokens.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
}

data class CamCgiResult(
    val raw: String,
    val result: String,
) {
    val isOk: Boolean
        get() = result.equals("ok", ignoreCase = true)
}

class CamCgiClient(
    private val http: OkHttpClient = Http.client,
) {
    internal var access: CameraAccess? = null

    internal var modern = false
    private var challenge: Int? = null

    internal suspend fun beginApproval(camCgiUrl: String, sync: Boolean) {
        modern = sync
        challenge = null
        if (!sync) return
        val probe = camCgiUrl.toHttpUrl().newBuilder()
            .addQueryParameter("mode", "accctrl").addQueryParameter("type", "req_acc_g").build()
        repeat(2) { attempt ->
            val fields = try {
                get(probe).trim().split(',')
            } catch (e: CameraHttpException) {
                if (e.statusCode !in listOf(400, 404, 405, 501)) throw e
                return
            } catch (e: java.io.IOException) {
                if (attempt == 1) throw e
                emptyList()
            }
            if (fields.firstOrNull()?.trim() == "ok") {
                challenge = fields.getOrNull(1)?.trim()?.toUIntOrNull(16)?.toInt()
                if (challenge != null) return
            }
            if (fields.firstOrNull()?.trim() in listOf("err_non_support", "err_param")) return
            if (attempt == 0) delay(120)
        }
    }

    internal suspend fun contentTotal(base: String): Int {
        val xml = try {
            get("$base?mode=get_content_info".toHttpUrl())
        } catch (_: CameraHttpException) {
            return 0
        } catch (_: java.io.IOException) {
            return 0
        }
        return Regex("""<total_content_number>\s*([0-9]{1,7})\s*</total_content_number>""")
            .find(xml)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    internal suspend fun warmUp(base: String) {
        for (query in listOf("mode=getinfo&type=capability", "mode=getstate", "mode=getinfo&type=curmenu")) {
            try {
                get("$base?$query".toHttpUrl())
            } catch (e: CameraHttpException) {
                if (e.statusCode == 401 || e.statusCode == 403) throw e
            } catch (_: java.io.IOException) {
                // Optional metadata must not prevent an otherwise valid Browse.
                break
            }
        }
    }

    suspend fun requestAccess(
        camCgiUrl: String,
        uuid: String,
        name: String,
    ): AccCtrlResponse = withContext(Dispatchers.IO) {
        val key = challenge
        val url = camCgiUrl.toHttpUrl().newBuilder()
            .addQueryParameter("mode", "accctrl")
            .addQueryParameter("type", if (key == null) "req_acc" else "req_acc_e")
            .addQueryParameter("value", if (key == null) uuid else encodeApproval(uuid, key))
            .addQueryParameter("value2", if (key == null) name else encodeApproval("CamFerry", key))
            .build()
        parseAccCtrl(get(url))
    }

    suspend fun waitForAccess(
        camCgiUrl: String,
        uuid: String,
        name: String,
        timeoutSeconds: Int = 60,
        onWaiting: suspend (Int, AccCtrlResponse) -> Unit,
    ): AccCtrlResponse {
        var response = requestAccess(camCgiUrl, uuid, name)
        var elapsed = 0
        while (response.isPending && elapsed < timeoutSeconds) {
            onWaiting(elapsed, response)
            delay(1000)
            response = requestAccess(camCgiUrl, uuid, name)
            elapsed++
        }
        return response
    }

    suspend fun playMode(camCgiUrl: String): CamCgiResult = withContext(Dispatchers.IO) {
        var last = CamCgiResult("", "")
        val attempts = if (modern) 3 else 5
        repeat(attempts) { attempt ->
            val url = camCgiUrl.toHttpUrl().newBuilder()
                .addQueryParameter("mode", "camcmd")
                .addQueryParameter("value", "playmode")
                .build()
            val parsed = parseXmlResult(get(url))
            last = parsed
            AppLog.d("CamCgi", "playmode attempt ${attempt + 1}: ${parsed.result}")
            if (parsed.isOk) return@withContext parsed
            if (parsed.result !in setOf("err_busy", "err_reject")) {
                return@withContext parsed
            }
            if (attempt + 1 < attempts) delay(if (modern) 1200 else 1000)
        }
        last
    }

    suspend fun release(
        camCgiUrl: String,
        uuid: String,
    ): CamCgiResult = withContext(Dispatchers.IO) {
        val url = camCgiUrl.toHttpUrl().newBuilder()
            .addQueryParameter("mode", "accctrl")
            .addQueryParameter("type", "req_acc_can")
            .addQueryParameter("value", uuid)
            .build()
        parseXmlResult(get(url))
    }

    private suspend fun get(url: HttpUrl): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", if (modern) "Panasonic Android/1 DM-CP" else Http.UA_DOWNLOAD)
            .get()
            .build()
        http.cameraCall(request, access).execute().use { response ->
            val body = response.body.string()
            AppLog.d("CamCgi", "${url.encodedPath} -> HTTP ${response.code}")
            if (!response.isSuccessful) {
                throw CameraHttpException(response.code, "cam.cgi HTTP ${response.code}")
            }
            body
        }
    }

    private fun parseAccCtrl(body: String): AccCtrlResponse {
        val trimmed = body.trim()
        if (trimmed.startsWith("<")) {
            val result = parseXmlResult(trimmed).result
            return AccCtrlResponse(trimmed, listOf(result))
        }
        return AccCtrlResponse(
            raw = trimmed,
            tokens = trimmed.split(",").map { it.trim() },
        )
    }

    private fun parseXmlResult(body: String): CamCgiResult {
        val result = XML_RESULT_REGEX.find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?: body.trim().take(200)
        return CamCgiResult(raw = body, result = result)
    }

    companion object {
        private val XML_RESULT_REGEX =
            Regex("<result>([^<]*)</result>", RegexOption.IGNORE_CASE)
    }
}
