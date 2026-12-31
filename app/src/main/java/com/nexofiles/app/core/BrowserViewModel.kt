package com.nexofiles.app.core

import android.app.Application
import android.os.Environment
import android.os.storage.StorageManager
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale
import java.security.MessageDigest

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("nexo", 0)
    private val workspace = File(app.filesDir, "workspace").apply { mkdirs() }.absolutePath
    var permitted by mutableStateOf(Environment.isExternalStorageManager()); private set
    var places by mutableStateOf(listOf(Place("Espacio de Nexo", workspace, "Privado"))); private set
    var favorites by mutableStateOf(prefs.getStringSet("favorites", emptySet())!!.toSet()); private set
    var sort by mutableStateOf(Sort.entries.firstOrNull { it.name == prefs.getString("sort", "") } ?: Sort.NAME); private set
    var grid by mutableStateOf(prefs.getBoolean("grid", false)); private set
    var hidden by mutableStateOf(prefs.getBoolean("hidden", false)); private set
    var darkMode by mutableStateOf(prefs.getString("theme", "Sistema") ?: "Sistema"); private set
    var accent by mutableIntStateOf(prefs.getInt("accent", 0)); private set
    var compact by mutableStateOf(prefs.getBoolean("compact", false)); private set
    var folderSizes by mutableStateOf(prefs.getBoolean("folderSizes", false)); private set
    var tabs by mutableStateOf(listOf(BrowserTab(1, workspace))); private set
    var leftId by mutableIntStateOf(1); private set
    var rightId by mutableIntStateOf(0); private set
    var focused by mutableIntStateOf(1); private set
    var dual by mutableStateOf(false); private set
    var clipboard by mutableStateOf<Clipboard?>(null); private set
    var status by mutableStateOf<TaskStatus?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    var capacity by mutableStateOf<Pair<Long, Long>?>(null); private set
    var trashItems by mutableStateOf(loadTrash()); private set
    var duplicateGroups by mutableStateOf<List<List<String>>>(emptyList()); private set
    var scanningDuplicates by mutableStateOf(false); private set

    private var nextId = 2
    private val loads = mutableMapOf<Int, Job>()
    private var task: Job? = null
    private var storageJob: Job? = null
    private var initializedStorage = false
    val active: BrowserTab get() = tabs.first { it.id == focused }
    val roots: List<String> get() = places.map { it.path }

    init { refreshPermission(first = true) }
    fun tell(text: String) { message = text }
    fun consumeMessage(text: String) { if (message == text) message = null }

    fun refreshPermission(first: Boolean = false) {
        val was = permitted
        permitted = Environment.isExternalStorageManager()
        storageJob?.cancel()
        storageJob = viewModelScope.launch {
            places = withContext(Dispatchers.IO) {
                val result = mutableListOf<Place>()
                if (permitted) {
                    val main = Environment.getExternalStorageDirectory().absolutePath
                    result += Place("Almacenamiento interno", main, "Dispositivo")
                    val manager = getApplication<Application>().getSystemService(StorageManager::class.java)
                    manager?.storageVolumes?.filter { !it.isPrimary && (it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY) }?.forEach {
                        it.directory?.let { dir -> result += Place(it.getDescription(getApplication()), dir.absolutePath, "Unidad extraíble") }
                    }
                }
                result + Place("Espacio de Nexo", workspace, "Privado")
            }
            val defaultPath = places.first().path
            if (first || !initializedStorage || (!was && permitted)) {
                initializedStorage = true
                update(focused) { it.copy(path = defaultPath, entries = emptyList(), back = emptyList(), forward = emptyList(), selected = emptySet(), query = "", recursive = false) }
            }
            // Remove unavailable volume locations without accessing other app directories.
            tabs.toList().forEach { t ->
                if (rootFor(t.path) == null) update(t.id) { it.copy(path = defaultPath, entries = emptyList(), back = emptyList(), forward = emptyList(), query = "", recursive = false, selected = emptySet()) }
                load(t.id)
            }
            refreshCapacity()
        }
    }
    fun rootFor(path: String): String? = roots.filter { path == it || path.startsWith(it.trimEnd('/') + "/") }.maxByOrNull { it.length }
    fun title(path: String): String = places.firstOrNull { it.path == path }?.label ?: File(path).name.ifBlank { path }
    fun getTab(id: Int) = tabs.firstOrNull { it.id == id }
    private fun update(id: Int, f: (BrowserTab) -> BrowserTab) { tabs = tabs.map { if (it.id == id) f(it) else it } }

    fun selectTab(id: Int) {
        if (getTab(id) == null) return
        if (id != leftId && id != rightId) {
            if (dual && focused == rightId) rightId = id else leftId = id
        }
        focused = id
        if (!dual) leftId = id
        refreshCapacity()
    }
    fun addTab(path: String = active.path) {
        if (tabs.size >= 12) { tell("Máximo de 12 pestañas"); return }
        val id = nextId++
        tabs = tabs + BrowserTab(id, if (rootFor(path) != null) path else places.first().path)
        selectTab(id)
        load(id)
    }
    fun closeTab(id: Int) {
        if (tabs.size <= 1) return
        loads.remove(id)?.cancel()
        val next = tabs.filterNot { it.id == id }
        tabs = next
        if (leftId == id) leftId = next.firstOrNull { it.id != rightId }?.id ?: next.first().id
        if (rightId == id) rightId = next.firstOrNull { it.id != leftId }?.id ?: 0
        if (rightId == 0 || rightId == leftId) { dual = false; rightId = 0 }
        if (focused == id || (!dual && focused != leftId)) focused = leftId
        refreshCapacity()
    }
    fun toggleDual() {
        if (dual) { dual = false; leftId = focused; rightId = 0 }
        else {
            leftId = focused
            rightId = tabs.firstOrNull { it.id != leftId }?.id ?: run {
                val id = nextId++; tabs = tabs + BrowserTab(id, active.path); load(id); id
            }
            dual = true
        }
        refreshCapacity()
    }
    fun navigate(id: Int, path: String) {
        val tab = getTab(id) ?: return
        if (rootFor(path) == null) { tell("Ubicación no disponible"); return }
        if (path == tab.path) { load(id); return }
        update(id) { it.copy(path = path, entries = emptyList(), back = (it.back + it.path).takeLast(80), forward = emptyList(), query = "", recursive = false, selected = emptySet()) }
        load(id); if (id == focused) refreshCapacity()
    }
    fun up(id: Int) {
        val tab = getTab(id) ?: return
        if (rootFor(tab.path) == tab.path) return
        File(tab.path).parent?.let { navigate(id, it) }
    }
    fun back(id: Int): Boolean {
        val t = getTab(id) ?: return false
        if (t.query.isNotEmpty()) { search(id, "", false); return true }
        if (t.selected.isNotEmpty()) { clearSelection(id); return true }
        val prev = t.back.lastOrNull() ?: return false
        if (rootFor(prev) == null) { update(id) { it.copy(back = emptyList()) }; return false }
        update(id) { it.copy(path = prev, entries = emptyList(), back = it.back.dropLast(1), forward = (it.forward + it.path).takeLast(80), query = "", recursive = false, selected = emptySet()) }
        load(id); refreshCapacity()
        return true
    }
    fun forward(id: Int) {
        val t = getTab(id) ?: return
        val next = t.forward.lastOrNull() ?: return
        if (rootFor(next) == null) return
        update(id) { it.copy(path = next, entries = emptyList(), forward = it.forward.dropLast(1), back = (it.back + it.path).takeLast(80), query = "", recursive = false, selected = emptySet()) }
        load(id); refreshCapacity()
    }
    fun refresh(id: Int = focused) { load(id); refreshCapacity() }
    fun search(id: Int, query: String, recursive: Boolean) {
        update(id) { it.copy(query = query, recursive = recursive, selected = emptySet(), entries = emptyList()) }
        load(id, debounce = true)
    }
    fun changeSort(value: Sort) { sort = value; prefs.edit().putString("sort", value.name).apply(); reloadAll() }
    fun toggleGrid() { grid = !grid; prefs.edit().putBoolean("grid", grid).apply() }
    fun toggleHidden() { hidden = !hidden; prefs.edit().putBoolean("hidden", hidden).apply(); reloadAll() }
    fun setTheme(value: String) { darkMode = value; prefs.edit().putString("theme", value).apply() }
    fun chooseAccent(value: Int) { accent = value.coerceIn(0, 5); prefs.edit().putInt("accent", accent).apply() }
    fun toggleCompact() { compact = !compact; prefs.edit().putBoolean("compact", compact).apply() }
    fun toggleFolderSizes() { folderSizes = !folderSizes; prefs.edit().putBoolean("folderSizes", folderSizes).apply(); reloadAll() }
    fun toggleFavorite(path: String) {
        favorites = if (path in favorites) favorites - path else favorites + path
        prefs.edit().putStringSet("favorites", favorites).apply()
    }
    fun toggleSelect(id: Int, path: String) {
        selectTab(id)
        update(id) { it.copy(selected = if (path in it.selected) it.selected - path else it.selected + path) }
    }
    fun clearSelection(id: Int = focused) { update(id) { it.copy(selected = emptySet()) } }
    fun selectAll(id: Int = focused) { update(id) { it.copy(selected = it.entries.map { e -> e.path }.toSet()) } }
    fun selectedFiles(id: Int = focused): List<File> = getTab(id)?.let { t -> t.entries.filter { it.path in t.selected }.map { it.file } } ?: emptyList()
    fun reloadAll() { tabs.toList().forEach { load(it.id) }; refreshCapacity() }

    private fun refreshCapacity() {
        val root = rootFor(active.path) ?: return
        viewModelScope.launch {
            val stat = withContext(Dispatchers.IO) { runCatching { File(root).let { it.totalSpace to it.usableSpace } }.getOrNull() }
            if (rootFor(active.path) == root) capacity = stat
        }
    }

    private data class Result(val items: List<FileItem>, val truncated: Boolean, val skipped: Boolean)
    private fun load(id: Int, debounce: Boolean = false) {
        loads.remove(id)?.cancel()
        val snapshot = getTab(id) ?: return
        val sorting = sort
        val showHidden = hidden
        update(id) { it.copy(loading = true, error = null, truncated = false) }
        loads[id] = viewModelScope.launch {
            try {
                if (debounce) delay(200)
                val result = withContext(Dispatchers.IO) {
                    val scope = this
                    val query = snapshot.query.trim()
                    val entries = ArrayList<FileItem>()
                    val folders = ArrayDeque<File>()
                    folders.add(File(snapshot.path))
                    var scanned = 0
                    var truncated = false
                    var skipped = false
                    outer@ while (folders.isNotEmpty()) {
                        scope.ensureActive()
                        val dir = folders.removeFirst()
                        if (Files.isSymbolicLink(dir.toPath())) continue
                        val children = dir.listFiles()
                        if (children == null) {
                            if (dir.absolutePath == snapshot.path) throw IOException("No se puede leer esta carpeta. Comprueba los permisos.")
                            skipped = true; continue
                        }
                        for (file in children) {
                            if (++scanned % 256 == 0) scope.ensureActive()
                            if (scanned > 300_000 || entries.size >= 150_000) { truncated = true; break@outer }
                            if (!showHidden && file.name.startsWith(".")) continue
                            if (file.name.startsWith(".nexo-stage-") || Files.isSymbolicLink(file.toPath())) continue
                            val isDir = file.isDirectory
                            if (snapshot.recursive && query.isNotBlank() && isDir) folders.add(file)
                            if (query.isEmpty() || file.name.contains(query, ignoreCase = true)) {
                                entries.add(FileItem(file.absolutePath, file.name, isDir, if (isDir && folderSizes) runCatching { FileEngine.size(file, FileEngine.NONE) }.getOrDefault(0) else if (isDir) 0 else file.length(), file.lastModified()))
                            }
                        }
                    }
                    val cmp = when (sorting) {
                        Sort.NAME -> compareBy<FileItem> { it.name.lowercase(Locale.ROOT) }
                        Sort.NAME_DESC -> compareByDescending<FileItem> { it.name.lowercase(Locale.ROOT) }
                        Sort.SIZE -> compareByDescending<FileItem> { it.length }
                        Sort.DATE -> compareByDescending<FileItem> { it.modified }
                        Sort.TYPE -> compareBy<FileItem> { it.ext }.thenBy { it.name.lowercase(Locale.ROOT) }
                    }
                    entries.sortWith(compareByDescending<FileItem> { it.directory }.then(cmp).thenBy { it.path })
                    Result(entries, truncated, skipped)
                }
                update(id) { t -> t.copy(entries = result.items, selected = t.selected.intersect(result.items.mapTo(HashSet()) { it.path }), loading = false, truncated = result.truncated,
                    error = if (result.skipped) "Algunas carpetas no se pudieron leer" else null) }
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { update(id) { it.copy(entries = emptyList(), selected = emptySet(), loading = false, error = e.message ?: "No se pudo cargar") } }
        }
    }

    fun copyToClipboard(move: Boolean) {
        if (status != null) { tell("Hay una operación en curso"); return }
        val files = selectedFiles()
        if (files.isEmpty()) return
        // When selection includes a folder and its descendant, keep only the folder.
        clipboard = Clipboard(minimal(files).map { it.absolutePath }, move)
        clearSelection()
        tell(if (move) "Listo para mover" else "Listo para copiar")
    }
    fun clearClipboard() { if (status == null) clipboard = null }
    private fun minimal(files: List<File>): List<File> {
        val paths = files.map { it.absolutePath }.toSet()
        return files.filter { file ->
            generateSequence(file.parentFile) { it.parentFile }.none { it.absolutePath in paths }
        }
    }
    fun paste(id: Int = focused) {
        val clip = clipboard ?: return
        val tab = getTab(id) ?: return
        val dest = File(tab.path)
        val remaining = clip.paths.toMutableList()
        runTask(if (clip.move) "Moviendo" else "Copiando", clip.paths.size, onEnd = {
            if (clip.move) clipboard = if (remaining.isEmpty()) null else Clipboard(remaining.toList(), true)
        }) { p, done ->
            clip.paths.forEach { path ->
                p.check()
                if (clip.move) FileEngine.move(File(path), dest, p) else FileEngine.copy(File(path), dest, p)
                remaining.remove(path); done()
            }
        }
    }
    fun transferOther(move: Boolean) {
        if (!dual || status != null) return
        val target = if (focused == leftId) rightId else leftId
        copyToClipboard(move); paste(target)
    }
    fun create(name: String, directory: Boolean) {
        val folder = File(active.path)
        runTask(if (directory) "Creando carpeta" else "Creando archivo", 1) { _, done ->
            if (directory) FileEngine.createFolder(folder, name) else FileEngine.createFile(folder, name)
            done()
        }
    }
    fun rename(files: List<File>, name: String) {
        runTask(if (files.size == 1) "Renombrando" else "Renombrando lote", files.size, cancellable = false) { _, done ->
            if (files.size == 1) FileEngine.rename(files.first(), name)
            else FileEngine.bulkRename(files, name)
            repeat(files.size) { done() }
        }
    }
    fun delete(files: List<File>) {
        val list = minimal(files)
        runTask("Enviando a papelera", list.size, cancellable = false) { _, done ->
            for (file in list) {
                if (rootFor(file.absolutePath) == file.absolutePath) throw IOException("No se permite eliminar una unidad")
                val stored = FileEngine.trash(file)
                trashItems = trashItems + (stored.absolutePath to file.absolutePath)
                saveTrash()
                done()
            }
        }
    }
    fun undoLastTrash() {
        val item = trashItems.lastOrNull() ?: run { tell("La papelera está vacía"); return }
        runTask("Restaurando elemento", 1, cancellable = false) { _, done ->
            FileEngine.restoreTrash(File(item.first), File(item.second).name); done()
            trashItems = trashItems.filterNot { it == item }; saveTrash()
        }
    }
    fun restoreTrashItem(storedPath: String) {
        val item = trashItems.firstOrNull { it.first == storedPath } ?: return
        runTask("Restaurando elemento", 1, cancellable = false) { _, done ->
            FileEngine.restoreTrash(File(item.first), File(item.second).name); done()
            trashItems = trashItems.filterNot { it == item }; saveTrash()
        }
    }
    fun emptyTrash() {
        val snapshot = trashItems
        runTask("Vaciando papelera", snapshot.size, cancellable = false) { p, done ->
            snapshot.forEach { (path, _) -> FileEngine.delete(File(path), p); done() }
            trashItems = emptyList(); saveTrash()
        }
    }
    private fun loadTrash(): List<Pair<String, String>> = prefs.getStringSet("trash", emptySet()).orEmpty().mapNotNull { row ->
        val split = row.split("\\t", limit = 2); if (split.size == 2 && File(split[0]).exists()) split[0] to split[1] else null
    }
    private fun saveTrash() { prefs.edit().putStringSet("trash", trashItems.map { it.first + "\\t" + it.second }.toSet()).apply() }
    fun compress(files: List<File>, name: String) {
        val folder = File(active.path)
        runTask("Comprimiendo ZIP", 1) { p, done -> FileEngine.createZip(minimal(files), folder, name, p); done() }
    }
    fun extract(file: File) {
        val folder = file.parentFile ?: return
        runTask("Extrayendo archivo", 1) { p, done ->
            when (file.extension.lowercase(Locale.ROOT)) {
                "zip" -> FileEngine.extractZip(file, folder, p)
                "tar" -> FileEngine.extractTar(file, folder, p)
                "gz" -> FileEngine.extractGzip(file, folder, p)
                "7z" -> FileEngine.extractSevenZ(file, folder, p)
                "rar" -> FileEngine.extractRar(file, folder, p)
                else -> throw IOException("Formato de archivo no compatible")
            }
            done()
        }
    }
    fun measureFolder(file: File) {
        var bytes = 0L
        runTask("Calculando tamaño", 1, success = { "Tamaño: " + formatBytes(bytes) }) { p, done -> bytes = FileEngine.size(file, p); done() }
    }
    fun findDuplicates() {
        if (scanningDuplicates) return
        val base = File(active.path); scanningDuplicates = true
        viewModelScope.launch {
            try {
                val groups = withContext(Dispatchers.IO) {
                    val candidates = mutableListOf<File>(); val queue = ArrayDeque<File>(); queue.add(base); var scanned = 0
                    while (queue.isNotEmpty()) {
                        ensureActive(); val dir = queue.removeFirst()
                        dir.listFiles()?.forEach { f ->
                            if (++scanned > 100_000) throw IOException("Límite de 100 000 elementos alcanzado")
                            if (Files.isSymbolicLink(f.toPath())) return@forEach
                            if (f.isDirectory) queue.add(f) else if (f.isFile && f.length() > 0) candidates.add(f)
                        }
                    }
                    val bySize = candidates.groupBy { it.length() }.values.filter { it.size > 1 }
                    val byHash = bySize.flatMap { sameSize -> sameSize.groupBy { file ->
                        val digest = MessageDigest.getInstance("SHA-256")
                        file.inputStream().buffered().use { input -> val buffer = ByteArray(64 * 1024); while (true) { ensureActive(); val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
                        digest.digest().joinToString("") { "%02x".format(it) }
                    }.values.filter { it.size > 1 } }
                    byHash.map { it.map(File::getAbsolutePath) }
                }
                duplicateGroups = groups
                tell(if (groups.isEmpty()) "No se encontraron duplicados" else "Encontrados ${groups.size} grupos duplicados")
            } catch (e: Exception) { tell(e.message ?: "No se pudo analizar duplicados") }
            finally { scanningDuplicates = false }
        }
    }
    fun cancelTask() { if (status?.cancellable == true) task?.cancel() }

    private fun runTask(
        label: String, total: Int, cancellable: Boolean = true,
        onEnd: () -> Unit = {}, success: () -> String = { "Operación completada" },
        action: (FileEngine.Progress, () -> Unit) -> Unit
    ) {
        if (status != null) { tell("Hay una operación en curso"); return }
        status = TaskStatus(label, total = total, cancellable = cancellable)
        task = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val scope = this
                    var bytes = 0L
                    var count = 0
                    var last = 0L
                    var current = ""
                    fun publish(force: Boolean) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (!force && now - last < 120) return
                        last = now
                        val value = TaskStatus(label, current, bytes, count, total, cancellable)
                        viewModelScope.launch { if (status?.label == label) status = value }
                    }
                    val callback = object : FileEngine.Progress {
                        override fun check() { scope.ensureActive() }
                        override fun advance(n: Long, name: String) { bytes += n; current = name; publish(false) }
                    }
                    action(callback) { count++; publish(true) }
                }
                tell(success())
            } catch (c: CancellationException) { tell("Operación cancelada; los elementos ya completados se conservaron") }
            catch (e: Exception) { tell("Operación interrumpida: " + (e.message ?: "Error de almacenamiento")) }
            finally { status = null; onEnd(); reloadAll() }
        }
    }
}
