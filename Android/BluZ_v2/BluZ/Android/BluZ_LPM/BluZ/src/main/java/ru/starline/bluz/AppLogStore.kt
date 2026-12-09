package ru.starline.bluz

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-scoped source of application log entries; producers (BLE, service, activity)
 * live outside the ViewModel lifecycle and may call [append] from any thread.
 * UI collects [entries] directly; HTML is built at the presentation boundary.
 */
object AppLogStore {
    private const val MAX_ENTRIES = 2000

    private val _entries = MutableStateFlow<List<AppLogEntry>>(emptyList())
    val entries: StateFlow<List<AppLogEntry>> = _entries.asStateFlow()

    @Volatile
    var levelThreshold: Int = 0

    private val nextId = AtomicLong(1L)
    private val dateFormat = DateTimeFormatter
        .ofPattern("dd-MM-yyyy HH:mm:ss", Locale.US)
        .withZone(ZoneId.systemDefault())

    /**
     * level: 0 - Ошибка, 1 - Информация, 2 - Предупреждение, 3 - Успешно,
     * 4 - Отладка, 5 - Отладка 2.
     */
    fun append(message: String, level: Int) {
        if (levelThreshold < level) return
        val entry = AppLogEntry(
            id = nextId.getAndIncrement(),
            timestampEpochMillis = System.currentTimeMillis(),
            level = level,
            message = message,
        )
        _entries.update { current ->
            val next = current + entry
            if (next.size <= MAX_ENTRIES) next else next.takeLast(MAX_ENTRIES)
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }

    fun toHtml(entries: List<AppLogEntry>): String {
        if (entries.isEmpty()) return ""
        val builder = StringBuilder(entries.size * 64)
        for (entry in entries) {
            builder
                .append(dateFormat.format(Instant.ofEpochMilli(entry.timestampEpochMillis)))
                .append(colorTag(entry.level))
                .append(entry.message)
                .append("</font><br>")
        }
        return builder.toString()
    }

    private fun colorTag(level: Int): String = when (level) {
        0 -> " <font color=#FF0000>"
        1 -> " <font color=#4DA3FF>"
        2 -> " <font color=#FFFF00>"
        3 -> " <font color=#00FF00>"
        4 -> " <font color=#3F3F3F>"
        5 -> " <font color=#FF00FF>"
        else -> " <font color=#7F7F7F>"
    }
}
