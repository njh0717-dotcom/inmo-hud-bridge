package com.inmohud.bridge

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object InspectorLogStore {
    private const val MAX_ENTRIES = 80
    private val entries = ArrayDeque<String>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.KOREA)

    @Synchronized
    fun append(raw: RawNavNotification, outcome: String) {
        val ts = timeFormat.format(Date(raw.timestampMs))
        val line = buildString {
            append("[$ts] ${raw.packageName} (ongoing=${raw.isOngoing})\n")
            append("  title: ${raw.title.ifBlank { "<empty>" }}\n")
            append("  text : ${raw.text.ifBlank { "<empty>" }}\n")
            if (raw.bigText.isNotBlank() && raw.bigText != raw.text) {
                append("  big  : ${raw.bigText}\n")
            }
            if (raw.subText.isNotBlank()) {
                append("  sub  : ${raw.subText}\n")
            }
            append("  => $outcome")
        }
        addEntry(line)
    }

    @Synchronized
    fun appendSimple(message: String) {
        val ts = timeFormat.format(Date())
        addEntry("[$ts] $message")
    }

    private fun addEntry(line: String) {
        if (entries.size >= MAX_ENTRIES) {
            entries.removeLast()
        }
        entries.addFirst(line)
        notifyListeners()
    }

    @Synchronized
    fun dumpText(): String {
        if (entries.isEmpty()) return "로그가 여기 표시됩니다."
        return entries.joinToString("\n\n")
    }

    @Synchronized
    fun clear() {
        entries.clear()
        notifyListeners()
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { it.invoke() }
    }
}
