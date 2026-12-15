package com.kitsch.gx85sync

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable emulator only. Requires the debug demo provider. */
@RunWith(AndroidJUnit4::class)
class VisualFlowTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Gx85SyncApp
    private val ui = inst.uiAutomation
    private val host = app.container
    private val args = InstrumentationRegistry.getArguments()

    private fun Node.descendants(): Sequence<Node> = sequence {
        if (!refresh()) return@sequence
        yield(this@descendants)
        for (i in 0 until childCount) getChild(i)?.let { yieldAll(it.descendants()) }
    }

    private fun nodes(): List<Node> {
        val root =
            ui.rootInActiveWindow?.takeIf { it.packageName == app.packageName }
                ?: ui.windows
                    .mapNotNull { it.root }
                    .firstOrNull { it.packageName == app.packageName }
        return root?.descendants()?.toList().orEmpty()
    }

    private fun Node.label() = (text ?: contentDescription)?.toString().orEmpty()

    private fun find(label: String, matches: (String) -> Boolean = { it.lines().contains(label) }): Node {
        val end = SystemClock.uptimeMillis() + 15000
        var forward = true
        var lastScroll = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() < end) {
            val tree = nodes()
            tree
                .firstOrNull { it.isVisibleToUser && matches(it.label()) }
                ?.let {
                    return it
                }
            if (SystemClock.uptimeMillis() - lastScroll > 1300) {
                val scroller =
                    tree.firstOrNull {
                        it.isScrollable &&
                            it.actionList.any { action ->
                                action == Node.AccessibilityAction.ACTION_SCROLL_DOWN ||
                                    action == Node.AccessibilityAction.ACTION_SCROLL_UP
                            }
                    }
                if (scroller != null) {
                    val direction =
                        if (forward) Node.AccessibilityAction.ACTION_SCROLL_DOWN
                        else Node.AccessibilityAction.ACTION_SCROLL_UP
                    if (direction !in scroller.actionList) forward = !forward
                    scroller.performAction(
                        if (forward) Node.ACTION_SCROLL_FORWARD else Node.ACTION_SCROLL_BACKWARD
                    )
                }
                lastScroll = SystemClock.uptimeMillis()
            }
            SystemClock.sleep(120)
        }
        capture("failure")
        error("Missing $label in " + nodes().map { it.label() }.filter { it.isNotEmpty() })
    }

    private fun tap(label: String) {
        repeat(8) {
            var node = find(label)
            while (!node.isClickable) node = node.parent ?: error("No click handler for $label")
            if (node.refresh() && node.isEnabled && node.performAction(Node.ACTION_CLICK)) {
                SystemClock.sleep(450)
                return
            }
            SystemClock.sleep(200)
        }
        error("Cannot click $label")
    }

    private fun touch(label: String) {
        val bounds = android.graphics.Rect()
        find(label).getBoundsInScreen(bounds)
        check(!bounds.isEmpty && ui.rootInActiveWindow?.packageName == app.packageName)
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event =
                MotionEvent.obtain(
                    down,
                    SystemClock.uptimeMillis(),
                    action,
                    bounds.exactCenterX(),
                    bounds.exactCenterY(),
                    0,
                )
            try {
                inst.sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
        SystemClock.sleep(500)
    }

    /** Inject touch contacts into the center of the visible image, away from system gestures. */
    private fun gesture(pinch: Boolean, left: Boolean = true) {
        val root = requireNotNull(ui.rootInActiveWindow)
        check(root.packageName == app.packageName)
        val bounds = android.graphics.Rect()
        root.getBoundsInScreen(bounds)
        val down = SystemClock.uptimeMillis()
        val pointers =
            Array(2) { index ->
                MotionEvent.PointerProperties().apply {
                    id = index
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
        fun event(action: Int, count: Int, t: Float) {
            val coords =
                Array(2) { index ->
                    MotionEvent.PointerCoords().apply {
                        val delta =
                            if (pinch) (if (index == 0) -1 else 1) * (0.06f + t * 0.25f)
                            else (if (left) 1 else -1) * (0.32f - t * 0.64f)
                        x = bounds.exactCenterX() + bounds.width() * delta
                        y = bounds.top + bounds.height() * 0.41f
                        pressure = 1f
                        size = 1f
                    }
                }
            val e =
                MotionEvent.obtain(
                    down,
                    SystemClock.uptimeMillis(),
                    action,
                    count,
                    pointers,
                    coords,
                    0,
                    0,
                    1f,
                    1f,
                    0,
                    0,
                    android.view.InputDevice.SOURCE_TOUCHSCREEN,
                    0,
                )
            try {
                inst.sendPointerSync(e)
            } finally {
                e.recycle()
            }
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        event(MotionEvent.ACTION_DOWN, 1, 0f)
        if (pinch) event(MotionEvent.ACTION_POINTER_DOWN or second, 2, 0f)
        for (step in 1..14) {
            SystemClock.sleep(16)
            event(MotionEvent.ACTION_MOVE, if (pinch) 2 else 1, step / 14f)
        }
        if (pinch) event(MotionEvent.ACTION_POINTER_UP or second, 2, 1f)
        event(MotionEvent.ACTION_UP, 1, 1f)
        SystemClock.sleep(700)
    }

    private fun capture(name: String) {
        SystemClock.sleep(380)
        val bitmap = requireNotNull(ui.takeScreenshot())
        val dir = File(app.cacheDir, "visual").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    private fun screen(label: String, name: String) {
        find(label)
        capture(name)
    }

    private fun start(photosMode: Boolean = false) {
        check(
            android.os.Build.MODEL.contains("sdk", true) ||
                android.os.Build.HARDWARE in setOf("ranchu", "goldfish")
        )
        ui.serviceInfo =
            ui.serviceInfo.apply {
                flags =
                    flags or
                        android.accessibilityservice.AccessibilityServiceInfo
                            .FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        kotlinx.coroutines.runBlocking { host.sessions.disconnect() }
        // The demo provider uses stable IDs across both theme runs on the API 26 emulator.
        if (photosMode && android.os.Build.VERSION.SDK_INT == 26) {
            val pictures = android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_PICTURES
            )
            File(pictures, "GX85Sync").listFiles().orEmpty()
                .filter { it.name.matches(Regex("CF1~demo~demo~[a-f0-9]{64}[.]JPG")) }
                .forEach { check(it.delete()) }
            kotlinx.coroutines.runBlocking { host.settingsStore.clearDownloadedIds() }
        }
        host.components.automatic(false)
        kotlinx.coroutines.runBlocking {
            host.settingsStore.selectPlugin(if (photosMode) "dev.camferry.plugin.demo" else "dev.camferry.plugin.gx85")
        }
        kotlinx.coroutines.runBlocking {
            host.settingsStore.setAlbumGridMode(true)
            host.settingsStore.setGalleryGridMode(true)
        }
        app.getSharedPreferences("appearance", 0)
            .edit()
            .putBoolean("dark", args.getString("dark") == "true")
            .apply()
        inst.startActivitySync(
            Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    @Test
    fun navigation() {
        start()
        screen("连接相机", "home")
        tap("连接相机")
        screen("打开 Wi-Fi 设置", "wifi")
        ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        SystemClock.sleep(600)
        tap("更多选项")
        screen("设置", "menu")
        tap("设置")
        screen("连接设置", "settings")
        tap("设备与插件")
        screen("已安装插件", "plugins")
        tap("返回")
        tap("连接设置")
        screen("设备地址", "address")
        tap("返回")
        tap("导入与存储")
        screen("默认导入格式", "storage")
        tap("清除导入记录")
        screen("取消", "clear")
        tap("取消")
        tap("返回")
        tap("连接诊断与脱敏日志")
        screen("预览并导出脱敏日志", "logs")
        tap("预览并导出脱敏日志")
        screen("复制", "export")
        tap("返回")
        tap("返回")
        tap("应用更新")
        screen("更新来源", "updates")
        tap("返回")
    }

    @Test
    fun photos() {
        start(photosMode = true)
        find("连接相机")
        tap("插件管理")
        find("已安装插件")
        val demo = find("演示协议") { it.startsWith("演示协议 ·") }
        val connect =
            generateSequence(demo) { it.parent }
                .firstNotNullOf { parent ->
                    parent.descendants().firstOrNull { it.label() == "连接" }
                }
        var button = connect
        while (!button.isClickable) button = requireNotNull(button.parent)
        check(button.performAction(Node.ACTION_CLICK))
        screen("测试相册", "directory")
        tap("测试相册")
        screen("选择照片", "camera")
        tap("切换到列表")
        screen("样例照片", "list")
        tap("切换到宫格")
        tap("选择照片")
        touch("全选已加载的可导入照片")
        screen("导入 2 张", "selected")
        touch("预览已选照片")
        screen("关闭照片预览", "remote")
        check(nodes().none { it.label() == "照片信息" })
        gesture(pinch = true)
        screen("还原照片", "remote-zoom")
        tap("还原照片")
        find("放大照片")
        gesture(pinch = false)
        screen("样例照片二", "remote-next")
        gesture(pinch = false, left = false)
        find("样例照片")
        tap("导入 2 张")
        screen("确认导入", "confirm")
        tap("导入 2 个文件")
        // Import stays in the same camera folder. Only explicit navigation opens tasks.
        find("选择照片")
        find("样例照片二")
        tap("查看任务")
        screen("导入完成", "tasks")
        tap("相机")
        find("样例照片二")
        tap("任务")
        find("查看详情")
        tap("查看详情")
        screen("文件明细", "detail")
        tap("查看已导入")
        screen("手机相册", "local")
        tap("RAW")
        capture("raw")
        tap("全部")
        tap("切换到列表")
        capture("local-list")
        tap("切换到宫格")
        var tile = find("已导入的演示照片") {
            it.startsWith("demo · demo ·") && it.contains("JPG")
        }
        capture("gallery-grid")
        while (!tile.isClickable) tile = requireNotNull(tile.parent)
        check(tile.performAction(Node.ACTION_CLICK))
        screen("关闭照片预览", "viewer")
        tap("照片信息")
        screen("完成", "metadata")
        tap("完成")
        gesture(pinch = true)
        screen("还原照片", "pinch")
        tap("还原照片")
        find("放大照片")
        tap("放大照片")
        screen("还原照片", "zoom")
        val share = android.graphics.Rect()
        find("分享").getBoundsInScreen(share)
        check(share.height() >= 14 * app.resources.displayMetrics.density) { "分享按钮文字被截断 $share" }
        tap("还原照片")
        find("放大照片")
        val title = nodes().first { it.label().startsWith("demo · demo ·") }.label()
        val first = nodes().any { it.label().startsWith("1 / ") }
        gesture(pinch = false, left = first)
        check(nodes().none { it.label() == title })
        capture("local-next")
        tap("关闭照片预览")
        find("手机相册")
    }
}
