package com.nexofiles.app.core

import java.io.File
import java.util.Locale

data class FileItem(val path: String, val name: String, val directory: Boolean, val length: Long, val modified: Long) {
    val file: File get() = File(path)
    val ext: String get() = if (directory) "" else name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

data class Place(val label: String, val path: String, val subtitle: String = "")
enum class Sort(val label: String) { NAME("Nombre A–Z"), NAME_DESC("Nombre Z–A"), SIZE("Mayor tamaño"), DATE("Más recientes"), TYPE("Tipo") }
data class BrowserTab(
    val id: Int, val path: String, val entries: List<FileItem> = emptyList(),
    val selected: Set<String> = emptySet(), val back: List<String> = emptyList(),
    val forward: List<String> = emptyList(), val query: String = "", val recursive: Boolean = false,
    val loading: Boolean = false, val error: String? = null, val truncated: Boolean = false
)
data class Clipboard(val paths: List<String>, val move: Boolean)
data class TaskStatus(val label: String, val current: String = "", val bytes: Long = 0, val complete: Int = 0, val total: Int = 0, val cancellable: Boolean = true)

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    var n = bytes.toDouble()
    var i = 0
    val units = listOf("B", "KB", "MB", "GB", "TB")
    while (n >= 1024 && i < units.lastIndex) { n /= 1024; i++ }
    return String.format(Locale.getDefault(), "%.1f %s", n, units[i])
}
