package com.kitsch.gx85sync

import com.kitsch.gx85sync.protocol.DownloadFileType as Type
import com.kitsch.gx85sync.protocol.DownloadFormat as Mode
import com.kitsch.gx85sync.ui.*
import org.junit.Assert.*
import org.junit.Test

class PhotoSelectionTest {
    private val jpg = Type.JPG
    private val raw = Type.ARW
    private val both = Mode.JPG_AND_RAW
    private fun photo(id: String, types: Set<Type>, saved: Set<Type> = emptySet()) =
        Photo(id, id, id, null, null, null, types, saved, types.associateWith { if (it == jpg) 10L else 40L })

    private fun cases(id: String) = listOf(emptySet(), setOf(jpg), setOf(raw), setOf(Type.RW2),
        setOf(jpg, raw), setOf(jpg, Type.RW2)).flatMap { types ->
        (0 until (1 shl types.size)).flatMap { mask ->
            val saved = types.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toSet()
            Mode.entries.map { photo(id, types, saved) to it }
        }
    }

    @Test fun twoPhotoMatrix() {
        val report = java.io.File("build/reports/photo-cases.csv")
        requireNotNull(report.parentFile).mkdirs()
        var count = 0
        report.printWriter().use { out ->
            out.println("编号,A可用,A已存,A偏好,B可用,B已存,B偏好,确认模式,待保存文件,已存跳过,缺失跳过,测试字节,结果")
            fun Set<Type>.names() = joinToString("+").ifEmpty { "无" }
            fun Mode.nameForUi() = label.replace("RW2", "RAW")
            for ((a, x) in cases("A")) for ((b, y) in cases("B")) {
                val choices = PhotoChoices().toggle(a, both).choose(a, x).choose(b, y).toggle(b, both)
                for (override in listOf(null) + Mode.entries) {
                    count++
                    val photos = listOf(a, b, a).filter { it.id in choices.selected }
                    val plan = ImportPlan(photos) { override ?: choices.mode(it, Mode.JPG) }
                    val expected = mutableListOf<String>()
                    var saved = 0
                    var missing = 0
                    var bytes = 0L
                    for ((p, preference) in listOf(a to x, b to y)) {
                        if (p.formats.isEmpty()) continue
                        val families = p.formats.map { it != jpg }.toSet()
                        val requested = when (override ?: preference) {
                            Mode.JPG -> setOf(false)
                            Mode.RAW -> setOf(true)
                            Mode.JPG_AND_RAW -> setOf(false, true)
                        }
                        val desired = if (override == null && families.size == 1) families else requested
                        for (family in desired) {
                            val type = p.formats.firstOrNull { (it != jpg) == family }
                            when {
                                type == null -> missing++
                                type in p.saved -> saved++
                                else -> {
                                    expected += p.id + "." + type.name
                                    bytes += if (family) 40 else 10
                                }
                            }
                        }
                    }
                    val actual = plan.pendingFiles.map { (p,t) -> p.id + "." + t.name }
                    assertEquals("case $count", expected, actual)
                    assertEquals("case $count", saved, plan.existing)
                    assertEquals("case $count", missing, plan.skipped)
                    assertEquals("case $count", bytes, plan.pendingBytes)
                    out.println(listOf(count,a.formats.names(),a.saved.names(),x.nameForUi(),
                        b.formats.names(),b.saved.names(),y.nameForUi(),override?.nameForUi() ?: "逐张",
                        actual.joinToString("+").ifEmpty { "无" },saved,missing,bytes,"通过").joinToString(","))
                }
            }
        }
        assertEquals(8100, count)
    }

    @Test fun swipeBackReselectAndRestore() {
        val a = photo("A", setOf(jpg,raw))
        val b = a.copy(id = "B")
        val c = photo("C", setOf(Type.RW2))
        var state = PhotoChoices().toggle(a, Mode.JPG).choose(b, Mode.RAW).toggle(b, Mode.JPG)
        assertEquals(Mode.JPG, state.mode(a, both))
        assertEquals(Mode.RAW, state.mode(b, both))
        state = state.toggle(a, both)
        assertEquals(setOf("B"), state.selected)
        state = state.selectAll(listOf(c,b,a), both)
        assertEquals(Mode.JPG, state.mode(a, both))
        assertEquals(Mode.RAW, state.mode(c, both))
        val buffer = java.io.ByteArrayOutputStream()
        java.io.ObjectOutputStream(buffer).use { it.writeObject(state) }
        val restored = java.io.ObjectInputStream(buffer.toByteArray().inputStream()).use { it.readObject() }
        assertEquals(state, restored)
        val changed = state.choose(a, both)
        assertEquals(Mode.RAW, changed.mode(b, both))
        assertEquals(both, changed.mode(a, Mode.JPG))
    }

    @Test fun refreshedFilesChangeOnlyTheirOwnSaveState() {
        val a = photo("A", setOf(jpg,raw))
        val b = a.copy(id = "B")
        val choices = PhotoChoices().selectAll(listOf(a,b), both)
        for ((saved,label) in listOf(emptySet<Type>() to "", setOf(jpg) to "JPG 已存",
            setOf(raw) to "RAW 已存", a.formats to "已导入", emptySet<Type>() to "")) {
            val updated = a.copy(saved = saved)
            assertEquals(label, updated.saveLabel)
            val plan = ImportPlan(listOf(b,updated)) { choices.mode(it, Mode.JPG) }
            assertEquals(4 - saved.size, plan.pendingFiles.size)
            assertEquals(2, plan.pendingFiles.count { it.first == b })
        }
    }
}
