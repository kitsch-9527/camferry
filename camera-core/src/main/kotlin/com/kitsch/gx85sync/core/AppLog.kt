package com.kitsch.gx85sync.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object AppLog {
    var output: (String) -> Unit = {}
    private const val MAX_LINES = 800
    private val formatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val lock = Any()
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()
    val recording = MutableStateFlow(true)

    fun d(tag: String, message: String) = append("D", tag, message)

    fun w(tag: String, message: String) = append("W", tag, message)

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val suffix = throwable?.let { ": ${it.javaClass.simpleName}: ${it.message}" } ?: ""
        append("E", tag, message + suffix)
    }

    private fun append(level: String, tag: String, message: String) {
        if (!recording.value) return
        val line = "${LocalTime.now().format(formatter)} $level/$tag $message"
        output(line)
        synchronized(lock) {
            val next = (_lines.value + line).takeLast(MAX_LINES)
            _lines.value = next
        }
    }

    fun clear() {
        synchronized(lock) {
            _lines.value = emptyList()
        }
    }
}
