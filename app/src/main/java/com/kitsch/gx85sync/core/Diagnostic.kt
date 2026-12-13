package com.kitsch.gx85sync.core

// Only known fields may leave the app. Never forward free-form exceptions or provider data.
private val header =
    Regex(
        """^(\d{2}:\d{2}:\d{2}\.\d{3} [DWE]/(?:Album|Network|Session|Connect|Download|MediaStore|Settings|协议|DIDL)) """
    )
private val events =
    listOf(
        "connected=true",
        "connected=false",
        "注册网络回调失败",
        "打开 Wi-Fi 设置失败",
        "连接相机失败",
        "连接成功",
        "相机会话正常",
        "相机会话无响应",
        "加载相册失败",
        "目录探测失败，保留连接",
        "分页加载",
        "开始",
        "完成",
        "404",
        "失败",
        "相机 Wi-Fi 已断开",
        "创建 pending",
        "自定义目录保存完成",
        "无法批量准备",
        "文件准备失败",
        "已准备",
        "恢复",
        "删除失败",
        "释放连接失败",
        "启动下载服务失败",
    )

private val transferSizes = Regex("""字节 目录=(?:null|[0-9]{1,19}) 响应=(?:null|[0-9]{1,19}) 实写=[0-9]{1,19}""")

private val resourceStats = Regex("""资源 条目=[0-9]{1,4} 有预览=[0-9]{1,4} 预览地址异常=[0-9]{1,4} 原片地址异常=[0-9]{1,4}""")
private val readFailure = Regex("""读取失败 (预览|导入) (HTTP[1-5][0-9]{2}|OFFLINE|TIMEOUT|UNAUTHORIZED|SESSION_EXPIRED|MISSING|INVALID_RESPONSE|UNKNOWN|CONNECT|PROTOCOL|ARGUMENT)""")

internal fun logReadFailure(preview: Boolean, error: Exception) {
    val reason = when (error) {
        is com.kitsch.gx85sync.protocol.CameraHttpException -> "HTTP${error.statusCode}"
        is java.net.ConnectException -> "CONNECT"
        is java.net.ProtocolException -> "PROTOCOL"
        is IllegalArgumentException -> "ARGUMENT"
        else -> camferry.FailureKind.classify(error).name
    }
    AppLog.w("Album", "读取失败 ${if (preview) "预览" else "导入"} $reason")
}

internal fun diagnostic(line: String): String {
    val match = header.find(line) ?: return "[隐藏未识别记录]"
    val message = line.drop(match.value.length)
    if (match.value.endsWith("D/Download ") && transferSizes.matches(message)) return line
    if (match.value.endsWith("D/Album ") && resourceStats.matches(message)) return line
    if (match.value.endsWith("W/Album ") && readFailure.matches(message)) return line
    val event = events.firstOrNull { message.startsWith(it) } ?: "事件"
    return match.value + event + " [详情已隐藏]"
}
