package com.nexofiles.app.core

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.Locale

enum class Category(val label: String, val extensions: Set<String>) {
    IMAGES("Imágenes", setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")),
    VIDEOS("Videos", setOf("mp4", "mkv", "webm", "mov", "3gp", "avi", "m4v", "ts")),
    AUDIO("Audio", setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")),
    DOCUMENTS("Documentos", setOf("pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "csv", "odt", "ods", "odp", "epub")),
    RECENT("Recientes", emptySet());
    fun accepts(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions
}

/** Reads Android's own media index, so categories open without scanning the disk. */
object MediaCatalog {
    private const val LIMIT = 20_000
    private const val MONTH_MS = 30L * 86_400_000L
    private val files: Uri = MediaStore.Files.getContentUri("external")

    /** [workspace] is private to Nexo and therefore never in Android's index. */
    suspend fun list(context: Context, category: Category, shared: Boolean, workspace: File): List<FileItem> {
        val found = LinkedHashMap<String, FileItem>()
        val since = System.currentTimeMillis() - MONTH_MS
        fun add(file: File) {
            if (file.name.startsWith(".")) return
            found[file.absolutePath] = FileItem(file.absolutePath, file.name, false, 0, 0)
        }
        workspace.walkTopDown().maxDepth(12).onEnter { !it.name.startsWith(".") || it == workspace }.take(LIMIT).forEach {
            if (it.isFile && (if (category == Category.RECENT) it.lastModified() >= since else category.accepts(it.name))) add(it)
        }
        if (shared) {
            val column = MediaStore.Files.FileColumns.MEDIA_TYPE
            val name = MediaStore.Files.FileColumns.DISPLAY_NAME
            val (where, args) = when (category) {
                Category.IMAGES -> "$column = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}" to emptyArray<String>()
                Category.VIDEOS -> "$column = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}" to emptyArray<String>()
                Category.AUDIO -> "$column = ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}" to emptyArray<String>()
                Category.DOCUMENTS -> category.extensions.joinToString(" OR ") { "$name LIKE ?" } to category.extensions.map { "%.$it" }.toTypedArray()
                Category.RECENT -> "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?" to arrayOf((since / 1000).toString())
            }
            val options = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")
                putInt(ContentResolver.QUERY_ARG_LIMIT, LIMIT)
            }
            val size = MediaStore.Files.FileColumns.SIZE
            val modified = MediaStore.Files.FileColumns.DATE_MODIFIED
            @Suppress("DEPRECATION") val data = MediaStore.Files.FileColumns.DATA
            context.contentResolver.query(files, arrayOf(data, name, size, modified), options, null)?.use { rows ->
                while (rows.moveToNext()) {
                    if (rows.position % 256 == 0) currentCoroutineContext().ensureActive()
                    rows.getString(0)?.let { path ->
                        val file = File(path)
                        if (!file.name.startsWith(".")) found[path] = FileItem(path, rows.getString(1) ?: file.name, false, rows.getLong(2), rows.getLong(3) * 1000L)
                    }
                }
            }
        }
        return found.values.toList()
    }

    /** Audio library by tags, from Android's index plus Nexo's private space. */
    suspend fun tracks(context: Context, shared: Boolean, workspace: File): List<Track> {
        val result = LinkedHashMap<String, Track>()
        if (shared) {
            @Suppress("DEPRECATION") val data = MediaStore.Audio.Media.DATA
            val columns = arrayOf(data, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION)
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, null, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE")?.use { rows ->
                while (rows.moveToNext() && result.size < LIMIT) {
                    if (rows.position % 256 == 0) currentCoroutineContext().ensureActive()
                    val path = rows.getString(0) ?: continue
                    fun tag(index: Int) = rows.getString(index).orEmpty().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
                    result[path] = Track(path, tag(1).ifBlank { File(path).nameWithoutExtension }, tag(2), tag(3), rows.getLong(4))
                }
            }
        }
        workspace.walkTopDown().maxDepth(12).take(LIMIT).filter { it.isFile && Category.AUDIO.accepts(it.name) }.forEach { result[it.absolutePath] = track(it) }
        return result.values.toList()
    }
    fun track(file: File) = Track(file.absolutePath, file.nameWithoutExtension, "", "", 0)
}
