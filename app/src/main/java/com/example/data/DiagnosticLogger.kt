package com.example.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

enum class LogLevel(val tag: String) {
    DEBUG("DBG"),
    INFO("INF"),
    WARN("WRN"),
    ERROR("ERR")
}

data class LogEntry(
    val id: Long,
    val timestampMs: Long,
    val formattedTime: String,
    val level: LogLevel,
    val component: String,
    val message: String,
    val details: String? = null
)

/**
 * Thread-safe bounded diagnostic ring-buffer logger mirrored to Android Logcat (`PicoLA`).
 * Designed for low overhead during high-rate USB bulk transfers and protocol decoding.
 */
object DiagnosticLogger {
    private const val ANDROID_TAG = "PicoLA"
    private const val MAX_ENTRIES = 500

    private val lock = Any()
    private val ringBuffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private var nextId = 1L
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun d(component: String, message: String, details: String? = null) =
        record(LogLevel.DEBUG, component, message, details)

    fun i(component: String, message: String, details: String? = null) =
        record(LogLevel.INFO, component, message, details)

    fun w(component: String, message: String, details: String? = null, throwable: Throwable? = null) =
        record(
            LogLevel.WARN,
            component,
            message,
            buildDetails(details, throwable)
        )

    fun e(component: String, message: String, details: String? = null, throwable: Throwable? = null) =
        record(
            LogLevel.ERROR,
            component,
            message,
            buildDetails(details, throwable)
        )

    private fun buildDetails(details: String?, throwable: Throwable?): String? {
        if (throwable == null) return details
        val tInfo = "${throwable::class.java.simpleName}: ${throwable.message ?: "no message"}"
        return if (details.isNullOrBlank()) tInfo else "$details | $tInfo"
    }

    private fun record(level: LogLevel, component: String, message: String, details: String?) {
        val androidMsg = if (details != null) "[$component] $message — $details" else "[$component] $message"
        when (level) {
            LogLevel.DEBUG -> Log.d(ANDROID_TAG, androidMsg)
            LogLevel.INFO -> Log.i(ANDROID_TAG, androidMsg)
            LogLevel.WARN -> Log.w(ANDROID_TAG, androidMsg)
            LogLevel.ERROR -> Log.e(ANDROID_TAG, androidMsg)
        }

        val now = System.currentTimeMillis()
        val snapshot: List<LogEntry>
        synchronized(lock) {
            val formatted = timeFormat.format(Date(now))
            val entry = LogEntry(
                id = nextId++,
                timestampMs = now,
                formattedTime = formatted,
                level = level,
                component = component,
                message = message,
                details = details
            )
            if (ringBuffer.size >= MAX_ENTRIES) {
                ringBuffer.removeFirst()
            }
            ringBuffer.addLast(entry)
            snapshot = ringBuffer.toList()
        }
        _entries.value = snapshot
    }

    fun clear() {
        synchronized(lock) {
            ringBuffer.clear()
            _entries.value = emptyList()
        }
        i("SYS", "Diagnostic log cleared")
    }

    fun exportAsText(): String {
        val snapshot = _entries.value
        if (snapshot.isEmpty()) return "No log entries recorded."
        val sb = StringBuilder(snapshot.size * 96)
        sb.appendLine("=== My Logic Analyzer Diagnostic Log ===")
        sb.appendLine("Entries: ${snapshot.size}")
        sb.appendLine()
        for (entry in snapshot) {
            sb.append("${entry.formattedTime} [${entry.level.tag}] [${entry.component}] ${entry.message}")
            if (!entry.details.isNullOrBlank()) {
                sb.append(" | ").append(entry.details)
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    /** Formats a short byte prefix into uppercase hex for protocol TX/RX debugging. */
    fun hexPreview(bytes: ByteArray, length: Int = bytes.size, maxBytes: Int = 24): String {
        if (length <= 0) return "<empty>"
        val count = minOf(length, maxBytes, bytes.size)
        val sb = StringBuilder(count * 3 + 8)
        for (i in 0 until count) {
            if (i > 0) sb.append(' ')
            sb.append(String.format(Locale.US, "%02X", bytes[i].toInt() and 0xFF))
        }
        if (length > count) sb.append(" ...(+${length - count}B)")
        return sb.toString()
    }
}
