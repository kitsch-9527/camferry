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

internal fun diagnostic(line: String): String {
    val match = header.find(line) ?: return "[隐藏未识别记录]"
    val message = line.drop(match.value.length)
    val event = events.firstOrNull { message.startsWith(it) } ?: "事件"
    return match.value + event + " [详情已隐藏]"
}
