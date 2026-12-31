package com.nexofiles.app.core

import java.io.File
import java.util.Locale

data class FileItem(val path: String, val name: String, val directory: Boolean, val length: Long, val modified: Long) {
    val sortKey: String = name.lowercase(Locale.ROOT)
    val file: File get() = File(path)
    /** Files the text editor may open. Its strict UTF-8 check has the last word. */
    val editable: Boolean get() = !directory && (ext in TEXT_EXTENSIONS || '.' !in name.drop(1))
    val ext: String = if (directory) "" else name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

val TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "xml", "html", "css", "js", "ts", "tsx", "kt", "java", "rs", "py", "sql", "log", "yaml", "yml", "ini", "sh", "gradle", "toml", "srt", "vtt", "conf", "properties", "bat")

data class Place(val label: String, val path: String, val subtitle: String = "")
enum class Sort(val label: String) { NAME("Nombre A–Z"), NAME_DESC("Nombre Z–A"), SIZE("Mayor tamaño"), DATE("Más recientes"), TYPE("Tipo") }
data class BrowserTab(
    val id: Int, val path: String, val entries: List<FileItem> = emptyList(),
    val selected: Set<String> = emptySet(), val back: List<String> = emptyList(),
    val forward: List<String> = emptyList(), val query: String = "", val recursive: Boolean = false,
    val loading: Boolean = false, val error: String? = null, val truncated: Boolean = false,
    /** When set, the tab shows this kind of file from every volume instead of [path]. */
    val category: Category? = null
)
/** What is seen, blurred, behind the whole app. */
enum class BackdropMode(val label: String) { WALLPAPER("Fondo de pantalla"), NEXO("Atardecer"), PICTURE("Imagen…"), NONE("Liso") }
data class Clipboard(val paths: List<String>, val move: Boolean)
data class TaskStatus(val label: String, val current: String = "", val bytes: Long = 0, val complete: Int = 0, val total: Int = 0, val cancellable: Boolean = true)

/** Storage report in progress or finished. */
data class Analysis(val folder: String, val running: Boolean, val files: Int = 0, val current: String = "", val report: StorageAnalyzer.Report? = null, val error: String? = null)
data class Comparison(val left: String, val right: String, val content: Boolean, val running: Boolean, val current: String = "", val entries: List<FolderCompare.Entry> = emptyList(), val error: String? = null)
/** File waiting for its password; [message] says why it is asked. */
data class PasswordRequest(val file: File, val message: String)
/** Text being edited. Lives in the view model so that rotating the screen keeps unsaved changes. */
data class Editor(val document: TextDocument, val saving: Boolean = false, val conflict: Boolean = false)
data class Cleanup(val cacheBytes: Long, val trashBytes: Map<String, Long>)

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    var n = bytes.toDouble()
    var i = 0
    val units = listOf("B", "KB", "MB", "GB", "TB")
    while (n >= 1024 && i < units.lastIndex) { n /= 1024; i++ }
    return String.format(Locale.getDefault(), "%.1f %s", n, units[i])
}
