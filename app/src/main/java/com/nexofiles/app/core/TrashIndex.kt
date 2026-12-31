package com.nexofiles.app.core

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** An item in the trash. [stored] is its hidden path; [original] is where it was. */
data class Trashed(val stored: String, val original: String, val date: Long) {
    /** False when it is on a volume that is not connected now, or was removed by another app. */
    val available: Boolean get() = File(stored).exists()
}

/** Ordered list of trashed items, kept even while their volume is disconnected. */
class TrashIndex(private val app: Application) {
    private val file = File(app.filesDir, "trash.json")
    var items by mutableStateOf(load()); private set

    private fun load(): List<Trashed> {
        runCatching {
            val rows = JSONArray(file.readText())
            return List(rows.length()) { i -> rows.getJSONObject(i).let { Trashed(it.getString("stored"), it.getString("original"), it.getLong("date")) } }
        }
        // Version 0.1.0 kept the list in preferences, separated by a literal "\t".
        return app.getSharedPreferences("nexo", 0).getStringSet("trash", emptySet()).orEmpty().mapNotNull { row ->
            val parts = row.split("\\t", limit = 2)
            if (parts.size == 2) Trashed(parts[0], parts[1], File(parts[0]).lastModified()) else null
        }
    }
    private fun change(next: List<Trashed>) {
        val rows = JSONArray()
        next.forEach { rows.put(JSONObject().put("stored", it.stored).put("original", it.original).put("date", it.date)) }
        val temp = File(app.filesDir, "trash.json.tmp")
        temp.writeText(rows.toString())
        temp.renameTo(file)
        items = next
    }
    @Synchronized fun add(stored: File, original: File) = change(items + Trashed(stored.absolutePath, original.absolutePath, System.currentTimeMillis()))
    @Synchronized fun addAll(entries: List<Pair<File, File>>) = change(items + entries.map { (stored, original) -> Trashed(stored.absolutePath, original.absolutePath, System.currentTimeMillis()) })
    @Synchronized fun remove(item: Trashed) = change(items.filterNot { it.stored == item.stored })
    @Synchronized fun removeAll(entries: Collection<Trashed>) { val paths = entries.mapTo(HashSet()) { it.stored }; change(items.filterNot { it.stored in paths }) }
    /** Take back items found on disk that the list had lost. Returns how many. */
    @Synchronized fun recover(paths: List<String>): Int {
        val known = items.mapTo(HashSet()) { it.stored }
        val lost = paths.filter { it !in known }.mapNotNull { path -> FileEngine.trashOrigin(File(path))?.let { Trashed(path, it.absolutePath, File(path).lastModified()) } }
        if (lost.isNotEmpty()) change(lost + items)
        return lost.size
    }
}
