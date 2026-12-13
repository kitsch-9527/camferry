package com.kitsch.gx85sync

import com.kitsch.gx85sync.core.diagnostic
import org.junit.Assert.*
import org.junit.Test

class ResourceDiagnosticTest {
    @Test fun retainsOnlyCountsAndKnownFailures() {
        for (line in listOf(
            "11:35:00.000 D/Album 资源 条目=11 有预览=11 预览地址异常=11 原片地址异常=11",
            "11:35:00.001 W/Album 读取失败 预览 TIMEOUT",
            "11:35:00.002 W/Album 读取失败 导入 HTTP403",
        )) {
            assertEquals(line, diagnostic(line))
            assertFalse(diagnostic("$line private.jpg").contains("private"))
        }
        assertFalse(diagnostic("11:35:00.003 W/Album 读取失败 导入 SECRET").contains("SECRET"))
    }
}
