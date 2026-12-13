@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.kitsch.gx85sync.ui

import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.navigation.compose.*
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.ui.components.*
import com.kitsch.gx85sync.ui.connect.ConnectScreen
import com.kitsch.gx85sync.ui.gallery.GalleryScreen
import com.kitsch.gx85sync.ui.log.LogScreen
import com.kitsch.gx85sync.ui.settings.SettingsScreen
import com.kitsch.gx85sync.ui.theme.Gx85SyncTheme

private val tabs = listOf("camera", "gallery", "tasks")
private val labels = listOf("相机", "已导入", "任务")
private val icons = listOf(R.drawable.ic_camera, R.drawable.ic_gallery, R.drawable.ic_tasks)
val LocalRoute = staticCompositionLocalOf<(String) -> Unit> { error("Missing navigation") }
private val LocalBusy = compositionLocalOf { false }

@Composable
fun AppNav(
    container: AppContainer,
    taskRequests: kotlinx.coroutines.channels.ReceiveChannel<Long>,
) {
    val nav = rememberNavController()
    fun go(page: String) {
        if (nav.currentDestination?.route == page) return
        if (page == "camera" && nav.popBackStack("camera", false)) return
        nav.navigate(page) {
            launchSingleTop = true
            if (page in tabs) {
                popUpTo("camera") { saveState = nav.currentDestination?.route in tabs }
                restoreState = true
            }
        }
    }
    val prefs = remember { container.appContext.getSharedPreferences("appearance", 0) }
    val systemDark = isSystemInDarkTheme()
    var override by remember {
        mutableStateOf(if (prefs.contains("dark")) prefs.getBoolean("dark", false) else null)
    }
    val dark = override ?: systemDark
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(view, dark) {
        val activity = view.context as? androidx.activity.ComponentActivity ?: return@LaunchedEffect
        val transparent = android.graphics.Color.TRANSPARENT
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(transparent, transparent) { dark },
            navigationBarStyle =
                SystemBarStyle.auto(0xE6FFFFFF.toInt(), 0xCC101512.toInt()) { dark },
        )
    }
    val queue by container.downloadRepository.queue.collectAsState()
    var requested by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(nav) {
        for (request in taskRequests) {
            when (request) {
                -1L -> go("updates")
                -2L -> go("components")
                else -> {
                    requested = request
                    go("tasks")
                }
            }
        }
    }
    Gx85SyncTheme(dark) {
        Surface(Modifier.fillMaxSize()) {
            val entry by nav.currentBackStackEntryAsState()
            val pending = rememberUpdates(container, queue.running || queue.remaining > 0,
                entry?.destination?.route == "camera") { go("updates") }
            CompositionLocalProvider(LocalRoute provides ::go, LocalBusy provides queue.running, LocalUpdates provides pending) {
                NavHost(nav, startDestination = "camera") {
                    composable("camera") {
                        ConnectScreen(
                            container,
                            onComponents = { go("components") },
                            onOpenLog = { go("log") },
                        )
                    }
                    composable("gallery") { GalleryScreen(container, onBack = { go("camera") }) }
                    composable("tasks") { Tasks(container, requested) { requested = null } }
                    composable("settings") {
                        Scaffold(topBar = { SubBar("设置") { nav.popBackStack() } }) { pad ->
                            Column(
                                Modifier.padding(pad)
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp)
                            ) {
                                Section("设备")
                                Option(R.drawable.ic_camera, "设备与插件", "管理协议适配器") {
                                    go("components")
                                }
                                Option(R.drawable.ic_wifi, "连接设置", "设备地址与连接选项") { go("advanced") }
                                Section("存储与外观")
                                Option(R.drawable.ic_folder, "导入与存储", "默认格式和保存位置") { go("storage") }
                                Option(R.drawable.ic_moon, "外观", if (dark) "深色" else "浅色") {
                                    override = !dark
                                    prefs.edit { putBoolean("dark", !dark) }
                                }
                                Section("帮助与关于")
                                Option(R.drawable.ic_info, "应用更新", "版本与更新来源") { go("updates") }
                                Option(R.drawable.ic_help, "连接诊断与脱敏日志", "记录、预览和导出") { go("log") }
                            }
                        }
                    }
                    listOf("advanced", "storage").forEach { page ->
                        composable(page) {
                            SettingsScreen(container, { nav.popBackStack() }, page == "storage")
                        }
                    }
                    listOf("components", "updates").forEach { page ->
                        composable(page) {
                            ComponentScreen(container, page == "updates") { nav.popBackStack() }
                        }
                    }
                    composable("log") { LogScreen { nav.popBackStack() } }
                }
            }
        }
    }
}

@Composable
fun MainBar(tab: Int, refresh: (() -> Unit)? = null) {
    val go = LocalRoute.current
    val updates = LocalUpdates.current
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(if (tab == 0) "影渡" else labels[tab]) },
        navigationIcon = {
            if (tab == 0)
                Image(
                    painterResource(R.drawable.camferry_mark),
                    null,
                    Modifier.padding(horizontal = 12.dp).size(32.dp).clip(RoundedCornerShape(9.dp)),
                )
        },
        actions = {
            Box {
                Action(R.drawable.ic_menu, if (updates.isEmpty()) "更多选项" else "更多选项，有更新") { menu = true }
                if (updates.isNotEmpty()) Badge(
                    Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(top = 8.dp, end = 9.dp),
                    containerColor = androidx.compose.ui.graphics.Color(0xFFD93025),
                )
            }
        },
    )
    if (menu)
        Sheet("更多选项", { menu = false }) {
            fun open(page: String) {
                menu = false
                go(page)
            }
            if (refresh != null)
                Option(R.drawable.ic_refresh, "重新加载", "刷新当前列表") {
                    menu = false
                    refresh()
                }
            Option(R.drawable.ic_settings, "设置", "连接、存储和外观") { open("settings") }
            Option(R.drawable.ic_info, "应用更新", if (updates.isEmpty()) "主程序与插件" else "${updates.size} 项可更新") { open("updates") }
            Option(R.drawable.ic_code, "插件管理", "设备与协议目录") { open("components") }
            Option(R.drawable.ic_folder, "文件路径设置", "JPG 与 RAW 保存位置") { open("storage") }
            Option(R.drawable.ic_help, "日志脱敏导出", "连接诊断与报告") { open("log") }
        }
}

@Composable
fun Dock(tab: Int) {
    val go = LocalRoute.current
    val busy = LocalBusy.current
    NavigationBar(
        windowInsets =
            controlInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        tabs.forEachIndexed { i, page ->
            NavigationBarItem(
                tab == i,
                { go(page) },
                icon = { BadgedBox(badge = { if (i == 2 && busy) Badge() }) { Glyph(icons[i]) } },
                label = { Text(labels[i]) },
            )
        }
    }
}
