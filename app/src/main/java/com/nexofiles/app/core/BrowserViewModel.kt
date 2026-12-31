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
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.UUID

class BrowserViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("nexo", 0)
    private val workspace = File(app.filesDir, "workspace").apply { mkdirs() }.canonicalPath // The engine reports canonical paths.
    var permitted by mutableStateOf(Environment.isExternalStorageManager()); private set
    var places by mutableStateOf(listOf(Place("Espacio de Nexo", workspace, "Privado"))); private set
    var favorites by mutableStateOf(prefs.getStringSet("favorites", emptySet())!!.toSet()); private set
    var sort by mutableStateOf(Sort.entries.firstOrNull { it.name == prefs.getString("sort", "") } ?: Sort.NAME); private set
    var grid by mutableStateOf(prefs.getBoolean("grid", false)); private set
    var hidden by mutableStateOf(prefs.getBoolean("hidden", false)); private set
    var darkMode by mutableStateOf(prefs.getString("theme", "Oscuro") ?: "Oscuro"); private set
    var accent by mutableIntStateOf(prefs.getInt("accent", 6)); private set
    var backdrop by mutableStateOf(BackdropMode.entries.firstOrNull { it.name == prefs.getString("backdrop", "") } ?: BackdropMode.WALLPAPER); private set
    val backdropFile = File(app.filesDir, "backdrop.img")
    /** Changes when the picture behind the app may have changed, so that it is read again. */
    var backdropStamp by mutableIntStateOf(0); private set
    var compact by mutableStateOf(prefs.getBoolean("compact", false)); private set
    var folderSizes by mutableStateOf(prefs.getBoolean("folderSizes", false)); private set
    var tabs by mutableStateOf(listOf(BrowserTab(1, workspace))); private set
    var leftId by mutableIntStateOf(1); private set
    var rightId by mutableIntStateOf(0); private set
    var focused by mutableIntStateOf(1); private set
    var dual by mutableStateOf(false); private set
    var clipboard by mutableStateOf<Clipboard?>(null); private set
    val status: TaskStatus? get() = OperationHub.status
    val paused: Boolean get() = OperationHub.paused
    val interrupted: Interrupted? get() = OperationHub.interrupted
    var message by mutableStateOf<String?>(null); private set
    var capacity by mutableStateOf<Pair<Long, Long>?>(null); private set
    private val trash = TrashIndex(app)
    val trashItems: List<Trashed> get() = trash.items
    private val network = NetworkPlaces(app)
    val servers: List<Server> get() = network.servers
    var home by mutableStateOf(true); private set
    var analysis by mutableStateOf<Analysis?>(null); private set
    var comparison by mutableStateOf<Comparison?>(null); private set
    var cleanup by mutableStateOf<Cleanup?>(null); private set
    var passwordRequest by mutableStateOf<PasswordRequest?>(null); private set
    var editor by mutableStateOf<Editor?>(null); private set
    /** Unsaved text of [editor]. */
    var editorText by mutableStateOf("")
    var video by mutableStateOf<FileItem?>(null); private set
    var videoPosition = 0L
    var tracks by mutableStateOf<List<Track>?>(null); private set
    val audio = AudioPlayer(app, ::tell)

    private var nextId = 2
    private val loads = mutableMapOf<Int, Job>()
    private val folderCache = object : LinkedHashMap<String, List<FileItem>>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>?) = size > 48
    }
    private var analysisJob: Job? = null
    private var compareJob: Job? = null
    private var storageJob: Job? = null
    private var initializedStorage = false
    val active: BrowserTab get() = tabs.first { it.id == focused }
    val roots: List<String> get() = places.map { it.path }

    private val onOperationEnd: (String) -> Unit = { text -> if (text.isNotEmpty()) tell(text); reloadAll() }

    init {
        OperationHub.attach(app)
        OperationHub.listener = onOperationEnd
        refreshPermission(first = true)
    }
    override fun onCleared() {
        if (OperationHub.listener === onOperationEnd) OperationHub.listener = null
        audio.release()
        // A running copy keeps its connection; the process ends the rest.
        if (OperationHub.status == null) Thread { network.close() }.start()
    }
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
                result + Place("Espacio de Nexo", workspace, "Privado") + network.servers.map { Place(it.name, it.path, NETWORK) }
            }
            val defaultPath = places.first().path
            if (first || !initializedStorage || (!was && permitted)) {
                initializedStorage = true
                // Do not undo a navigation made while the volumes were being read.
                if (active.path == workspace && active.back.isEmpty()) update(focused) { it.copy(path = defaultPath, entries = emptyList(), back = emptyList(), forward = emptyList(), selected = emptySet(), query = "", recursive = false, category = null) }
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
    fun title(tab: BrowserTab): String = tab.category?.label ?: title(tab.path)
    fun getTab(id: Int) = tabs.firstOrNull { it.id == id }
    private fun update(id: Int, f: (BrowserTab) -> BrowserTab) { tabs = tabs.map { if (it.id == id) f(it) else it } }

    fun selectTab(id: Int) {
        if (getTab(id) == null) return
        if (id != leftId && id != rightId) {
            if (dual && focused == rightId) rightId = id else leftId = id
        }
        focused = id
        home = false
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
        home = false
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
        home = false
        if (path == tab.path && tab.category == null) { load(id); return }
        update(id) { it.copy(path = path, category = null, entries = emptyList(), back = (it.back + it.path).takeLast(80), forward = emptyList(), query = "", recursive = false, selected = emptySet()) }
        load(id); if (id == focused) refreshCapacity()
    }
    fun up(id: Int) {
        val tab = getTab(id) ?: return
        if (tab.category != null || rootFor(tab.path) == tab.path) return
        File(tab.path).parent?.let { navigate(id, it) }
    }
    fun back(id: Int): Boolean {
        val t = getTab(id) ?: return false
        if (t.query.isNotEmpty()) { search(id, "", false); return true }
        if (t.selected.isNotEmpty()) { clearSelection(id); return true }
        if (t.category != null) { update(id) { it.copy(category = null, entries = emptyList()) }; load(id); home = true; return true }
        val prev = t.back.lastOrNull() ?: return false
        if (rootFor(prev) == null) { update(id) { it.copy(back = emptyList()) }; return false }
        update(id) { it.copy(path = prev, entries = emptyList(), back = it.back.dropLast(1), forward = (it.forward + it.path).takeLast(80), query = "", recursive = false, selected = emptySet()) }
        load(id); refreshCapacity()
        return true
    }
    fun forward(id: Int) {
        val t = getTab(id) ?: return
        if (t.category != null) return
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
    fun changeSort(value: Sort) { sort = value; prefs.edit().putString("sort", value.name).apply(); resortLoaded() }
    fun toggleGrid() { grid = !grid; prefs.edit().putBoolean("grid", grid).apply() }
    fun toggleHidden() { hidden = !hidden; prefs.edit().putBoolean("hidden", hidden).apply(); reloadAll() }
    fun setTheme(value: String) { darkMode = value; prefs.edit().putString("theme", value).apply() }
    fun chooseAccent(value: Int) { accent = value.coerceIn(0, 6); prefs.edit().putInt("accent", accent).apply() }
    fun chooseBackdrop(value: BackdropMode) { backdrop = value; prefs.edit().putString("backdrop", value.name).apply() }
    private var wallpaperId = 0
    /** Called each time the app comes to the front; Android numbers each wallpaper. */
    fun checkWallpaper(id: Int) { if (id != wallpaperId) { wallpaperId = id; if (backdrop == BackdropMode.WALLPAPER) backdropStamp++ } }
    /** Keeps a private copy of the chosen picture: access to the original ends with the session. */
    fun useBackdropPicture(uri: android.net.Uri) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val part = File(backdropFile.path + ".part")
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)!!.use { input -> part.outputStream().use(input::copyTo) }
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(part.path, bounds)
                    bounds.outWidth > 0 && part.renameTo(backdropFile)
                }.getOrDefault(false).also { if (!it) part.delete() }
            }
            if (saved) { chooseBackdrop(BackdropMode.PICTURE); backdropStamp++ } else tell("No se pudo usar esa imagen")
        }
    }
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
    private fun resortLoaded() { tabs = tabs.map { t -> if (t.loading) t else t.copy(entries = t.entries.sortedWith(comparator(if (t.category == Category.RECENT) Sort.DATE else sort))) } }

    fun showHome() { home = true; refreshCapacity() }
    fun leaveHome() { home = false }
    fun openCategory(category: Category) {
        home = false
        update(focused) { it.copy(category = category, query = "", recursive = false, selected = emptySet(), entries = emptyList()) }
        load(focused)
    }

    private fun refreshCapacity() {
        val root = rootFor(active.path)?.takeUnless(NetworkPlaces::isRemote) ?: places.first().path
        viewModelScope.launch {
            val stat = withContext(Dispatchers.IO) { runCatching { File(root).let { it.totalSpace to it.usableSpace } }.getOrNull() }
            capacity = stat
        }
    }

    private fun comparator(sorting: Sort): Comparator<FileItem> {
        val cmp = when (sorting) {
            Sort.NAME -> compareBy<FileItem> { it.sortKey }
            Sort.NAME_DESC -> compareByDescending<FileItem> { it.sortKey }
            Sort.SIZE -> compareByDescending<FileItem> { it.length }
            Sort.DATE -> compareByDescending<FileItem> { it.modified }
            Sort.TYPE -> compareBy<FileItem> { it.ext }.thenBy { it.sortKey }
        }
        return compareByDescending<FileItem> { it.directory }.then(cmp).thenBy { it.path }
    }
    private fun listRemote(scope: CoroutineScope, tab: BrowserTab, showHidden: Boolean, sorting: Sort): Result {
        val query = tab.query.trim()
        val entries = ArrayList<FileItem>()
        val folders = ArrayDeque(listOf(tab.path))
        var scanned = 0
        var skipped = false
        while (folders.isNotEmpty()) {
            scope.ensureActive()
            val folder = folders.removeFirst()
            val children = try { network.list(folder) } catch (e: IOException) { if (folder == tab.path) throw e; skipped = true; continue }
            for (item in children) {
                // Every folder is a request to the server, so search less than on the device.
                if (++scanned > 50_000) { entries.sortWith(comparator(sorting)); return Result(entries, true, skipped) }
                if (item.name.startsWith(FileEngine.STAGE_PREFIX) || !showHidden && item.name.startsWith(".")) continue
                if (tab.recursive && query.isNotEmpty() && item.directory) folders.add(item.path)
                if (query.isEmpty() || item.name.contains(query, ignoreCase = true)) entries.add(item)
            }
        }
        entries.sortWith(comparator(sorting))
        return Result(entries, false, skipped)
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
                val started = android.os.SystemClock.elapsedRealtime()
                // Show the last known contents at once. The folder is always read again, because it may have changed.
                if (snapshot.category == null && snapshot.query.isBlank() && snapshot.entries.isEmpty()) synchronized(folderCache) { folderCache[snapshot.path] }?.let { known ->
                    val items = withContext(Dispatchers.Default) { known.filter { showHidden || !it.name.startsWith(".") }.sortedWith(comparator(sorting)) }
                    update(id) { it.copy(entries = items) }
                }
                val result = withContext(Dispatchers.IO) {
                    val scope = this
                    val query = snapshot.query.trim()
                    val entries = ArrayList<FileItem>()
                    if (snapshot.category != null) {
                        val all = MediaCatalog.list(getApplication(), snapshot.category, permitted, File(workspace))
                        all.filterTo(entries) { query.isEmpty() || it.name.contains(query, ignoreCase = true) }
                        entries.sortWith(comparator(if (snapshot.category == Category.RECENT) Sort.DATE else sorting))
                        return@withContext Result(entries, false, false)
                    }
                    if (NetworkPlaces.isRemote(snapshot.path)) return@withContext listRemote(this, snapshot, showHidden, sorting)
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
                            if (file.name.startsWith(FileEngine.STAGE_PREFIX) || file.name.startsWith(FileEngine.TRASH_PREFIX)) continue
                            val attrs = try { Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) } catch (_: IOException) { continue }
                            if (attrs.isSymbolicLink) continue
                            val isDir = attrs.isDirectory
                            if (snapshot.recursive && query.isNotBlank() && isDir) folders.add(file)
                            if (query.isEmpty() || file.name.contains(query, ignoreCase = true)) {
                                entries.add(FileItem(file.absolutePath, file.name, isDir, if (isDir && folderSizes) runCatching { FileEngine.size(file, FileEngine.NONE) }.getOrDefault(0) else if (isDir) 0 else attrs.size(), attrs.lastModifiedTime().toMillis()))
                            }
                        }
                    }
                    entries.sortWith(comparator(sorting))
                    if (snapshot.query.isBlank() && !snapshot.recursive) synchronized(folderCache) { folderCache[snapshot.path] = entries.toList() }
                    Result(entries, truncated, skipped)
                }
                Metrics.record(if (snapshot.category != null) "Abrir categoría" else if (snapshot.query.isNotBlank()) "Buscar" else "Abrir carpeta", android.os.SystemClock.elapsedRealtime() - started, result.items.size)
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
        if (tab.category != null) { tell("Abre una carpeta para pegar"); return }
        transfer(clip.paths, tab.path, clip.move) { remaining -> if (clip.move) clipboard = if (remaining.isEmpty()) null else Clipboard(remaining, true) }
    }
    /** Copy or move, leaving a journal so that it can continue if the system stops the app. */
    private fun transfer(paths: List<String>, destination: String, move: Boolean, onEnd: (List<String>) -> Unit = {}) {
        val remaining = paths.toMutableList()
        if (NetworkPlaces.isRemote(destination) || paths.any(NetworkPlaces::isRemote)) {
            // No journal: after a restart the server may be out of reach or changed.
            runTask(if (move) "Moviendo por la red" else "Copiando por la red", paths.size, onEnd = { onEnd(remaining.toList()) }) { p, done ->
                paths.forEach { p.check(); network.transfer(it, destination, move, p); remaining.remove(it); done() }
            }
            return
        }
        runTask(if (move) "Moviendo" else "Copiando", paths.size, onEnd = { onEnd(remaining.toList()) }) { p, done ->
            val target = File(destination)
            OperationHub.record(paths, destination, move)
            paths.forEachIndexed { index, path ->
                p.check()
                if (move) FileEngine.move(File(path), target, p) else FileEngine.copy(File(path), target, p)
                remaining.remove(path); OperationHub.recordDone(index + 1); done()
            }
        }
    }
    fun resumeInterrupted() {
        if (status != null) return
        val work = OperationHub.takeInterrupted() ?: return
        clearStage(work.destination)
        val present = work.pending.filter { File(it).exists() }
        if (present.isEmpty()) { OperationHub.discardInterrupted(); tell("Los elementos pendientes ya no están en su origen") }
        else transfer(present, work.destination, work.move)
    }
    fun discardInterrupted() {
        val work = interrupted ?: return
        if (status != null) return
        clearStage(work.destination)
        OperationHub.discardInterrupted()
    }
    /** Remove what the interrupted copy left half-written. Its originals are never in a stage folder. */
    private fun clearStage(destination: String) {
        val before = PROCESS_START
        viewModelScope.launch(Dispatchers.IO) {
            File(destination).listFiles { f -> f.name.startsWith(FileEngine.STAGE_PREFIX) && f.lastModified() < before }?.forEach { runCatching { FileEngine.delete(it, FileEngine.NONE) } }
        }
    }
    fun transferOther(move: Boolean) {
        if (!dual || status != null) return
        val target = if (focused == leftId) rightId else leftId
        copyToClipboard(move); paste(target)
    }
    fun create(name: String, directory: Boolean) {
        if (active.category != null) { tell("Abre una carpeta para crear elementos"); return }
        val folder = File(active.path)
        if (NetworkPlaces.isRemote(folder.path)) {
            runTask("Creando en el servidor", 1) { _, done ->
                val (share, inner) = network.resolve(folder.path)
                if (directory) share.createFolder(inner, name) else share.createFile(inner, name)
                done()
            }
            return
        }
        runTask(if (directory) "Creando carpeta" else "Creando archivo", 1) { _, done ->
            if (directory) FileEngine.createFolder(folder, name) else FileEngine.createFile(folder, name)
            done()
        }
    }
    fun rename(files: List<File>, name: String) {
        if (files.any { NetworkPlaces.isRemote(it.path) }) {
            if (files.size > 1) { tell("En la red solo se renombra un elemento a la vez"); return }
            runTask("Renombrando en el servidor", 1, cancellable = false) { _, done ->
                val (share, inner) = network.resolve(files.first().path)
                share.rename(inner, name); done()
            }
            return
        }
        runTask(if (files.size == 1) "Renombrando" else "Renombrando lote", files.size, cancellable = false) { _, done ->
            if (files.size == 1) FileEngine.rename(files.first(), name)
            else FileEngine.bulkRename(files, name)
            repeat(files.size) { done() }
        }
    }
    fun delete(files: List<File>, onEnd: () -> Unit = {}) {
        val list = minimal(files)
        if (list.any { NetworkPlaces.isRemote(it.path) }) {
            runTask("Eliminando del servidor", list.size, onEnd = onEnd) { p, done ->
                list.forEach { val (share, inner) = network.resolve(it.path); share.delete(inner, p); done() }
            }
            return
        }
        runTask("Enviando a papelera", list.size, cancellable = false, onEnd = onEnd) { _, done ->
            val moved = ArrayList<Pair<File, File>>()
            for (file in list) {
                if (rootFor(file.absolutePath) == file.absolutePath) throw IOException("No se permite eliminar una unidad")
                moved += FileEngine.trash(file) to file
                done()
            }
            trash.addAll(moved)
        }
    }
    fun undoLastTrash() { trashItems.lastOrNull { it.available }?.let(::restore) ?: tell("No hay elementos que restaurar") }
    fun restore(item: Trashed) {
        runTask("Restaurando elemento", 1, cancellable = false) { p, done ->
            val stored = File(item.stored)
            // Its folder may have been renamed or moved since; restore beside where it is now.
            FileEngine.moveTo(stored, FileEngine.trashOrigin(stored) ?: File(item.original), p)
            trash.remove(item); done()
        }
    }
    /** Permanent. Items on a disconnected volume are kept in the list. */
    fun purgeTrash(items: List<Trashed>, onEnd: () -> Unit = {}) {
        val present = items.filter { it.available }
        runTask("Vaciando papelera", present.size, onEnd = onEnd) { p, done ->
            present.forEach { FileEngine.delete(File(it.stored), p); done() }
            trash.removeAll(present)
        }
    }
    /** Drop entries whose file no longer exists although its volume is connected. */
    fun forgetMissing() = trashItems.filter { !it.available && rootFor(it.original) != null }.forEach(trash::remove)
    fun compress(files: List<File>, name: String) {
        if (needsLocal(files)) return
        val folder = if (active.category == null) File(active.path) else files.firstOrNull()?.parentFile ?: return
        runTask("Comprimiendo ZIP", 1) { p, done -> FileEngine.createZip(minimal(files), folder, name, p); done() }
    }
    fun extract(file: File, password: String? = null) {
        if (needsLocal(listOf(file))) return
        val folder = file.parentFile ?: return
        passwordRequest = null
        runTask("Extrayendo archivo", 1, onFailure = { e ->
            (e is FileEngine.PasswordRequired).also { if (it) passwordRequest = PasswordRequest(file, e.message.orEmpty()) }
        }) { p, done -> FileEngine.extractArchive(file, folder, password, p); done() }
    }
    fun cancelPassword() { passwordRequest = null }
    fun measureFolder(file: File) {
        if (needsLocal(listOf(file))) return
        var bytes = 0L
        runTask("Calculando tamaño", 1, success = { "Tamaño: " + formatBytes(bytes) }) { p, done -> bytes = FileEngine.size(file, p); done() }
    }
    fun saveServer(server: Server, password: String?, onResult: (String?) -> Unit) {
        if (status != null) { onResult("Espera a que termine la operación en curso"); return }
        viewModelScope.launch {
            val failure = try { withContext(Dispatchers.IO) { network.save(server, password) }; null }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { e.message ?: "No se pudo conectar" }
            if (failure == null) { showNetworkPlaces(); navigate(focused, server.path) }
            onResult(failure)
        }
    }
    fun removeServer(server: Server) {
        if (status != null) { tell("Espera a que termine la operación en curso"); return }
        viewModelScope.launch {
            try { withContext(Dispatchers.IO) { network.remove(server) } }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { tell(e.message ?: "No se pudo quitar"); return@launch }
            val root = server.path
            fun gone(path: String) = path == root || path.startsWith("$root/")
            favorites.filter(::gone).forEach(::toggleFavorite)
            if (clipboard?.paths?.any(::gone) == true) clipboard = null
            showNetworkPlaces()
            tabs.filter { gone(it.path) }.forEach { t ->
                update(t.id) { it.copy(path = places.first().path, entries = emptyList(), selected = emptySet(), query = "", recursive = false) }
                load(t.id)
            }
        }
    }
    private fun showNetworkPlaces() { places = places.filter { it.subtitle != NETWORK } + network.servers.map { Place(it.name, it.path, NETWORK) } }

    /** Give [then] a file that other apps and viewers can read: itself, or a temporary copy if it is on a server. */
    fun withLocal(file: File, then: (File) -> Unit) {
        if (!NetworkPlaces.isRemote(file.path)) { then(file); return }
        val item = tabs.firstNotNullOfOrNull { t -> t.entries.firstOrNull { it.path == file.path } }
        if (item == null || item.directory) { tell("Solo se pueden abrir o compartir archivos"); return }
        if (item.length > 150L * 1024 * 1024) { tell("Es un archivo grande: cópialo primero a este dispositivo"); return }
        var copy: File? = null
        runTask("Abriendo desde la red", 1, success = { copy?.let(then); "" }) { p, done ->
            val folder = File(getApplication<Application>().cacheDir, "exports/${UUID.randomUUID()}").apply { mkdirs() }
            // Copies are useful for a while, not forever.
            folder.parentFile?.listFiles()?.filter { it.isDirectory && System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { runCatching { FileEngine.delete(it, FileEngine.NONE) } }
            val (share, inner) = network.resolve(file.path)
            copy = share.download(inner, folder, p); done()
        }
    }
    /** Editing or extracting a temporary copy would lose the result, so ask for a real one. */
    private fun needsLocal(files: List<File>): Boolean {
        val cache = getApplication<Application>().cacheDir.path + "/"
        return files.any { NetworkPlaces.isRemote(it.path) || it.path.startsWith(cache) }.also { if (it) tell("Cópialo primero a una carpeta de este dispositivo") }
    }

    fun cancelTask() = OperationHub.cancel()
    fun togglePause() = OperationHub.togglePause()

    private fun runTask(
        label: String, total: Int, cancellable: Boolean = true,
        onEnd: () -> Unit = {}, onFailure: (Exception) -> Boolean = { false }, success: () -> String = { "Operación completada" },
        action: (FileEngine.Progress, () -> Unit) -> Unit
    ) {
        if (!OperationHub.run(label, total, cancellable, onEnd, onFailure, success) { p, done -> action(p, done) }) tell("Hay una operación en curso")
    }

    /** Runs beside file operations: it only reads. [publish] gets the current name a few times per second. */
    private fun readerProgress(scope: CoroutineScope, publish: (Int, String) -> Unit) = object : FileEngine.Progress {
        private var last = 0L
        private var files = 0
        override fun check() { scope.ensureActive() }
        override fun advance(bytes: Long, name: String) {
            if (bytes == 0L) files++
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - last < 200) return
            last = now
            val count = files
            scope.launch(Dispatchers.Main) { publish(count, name) }
        }
    }
    fun analyze(folder: String = analysisFolder()) {
        analysisJob?.cancel()
        analysis = Analysis(folder, running = true)
        analysisJob = viewModelScope.launch {
            try {
                val report = Metrics.measure<StorageAnalyzer.Report>("Analizar almacenamiento", { it.files }) {
                    withContext(Dispatchers.IO) {
                        StorageAnalyzer.analyze(File(folder), true, System.currentTimeMillis(), readerProgress(this) { count, name -> analysis = analysis?.copy(files = count, current = name) })
                    }
                }
                val recovered = withContext(Dispatchers.IO) { trash.recover(report.trashed) }
                analysis = Analysis(folder, running = false, files = report.files, report = report)
                if (recovered > 0) tell("Se recuperaron $recovered elementos perdidos de la papelera")
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { analysis = Analysis(folder, running = false, error = e.message ?: "No se pudo analizar") }
        }
    }
    private fun analysisFolder(): String = if (home || active.category != null || NetworkPlaces.isRemote(active.path)) places.first().path else active.path
    fun cancelAnalysis() { analysisJob?.cancel(); analysis = null }
    /** Refresh the report after sending items to the trash, without a second scan. */
    fun deleteAnalyzed(paths: Set<String>) {
        delete(paths.map(::File)) {
            val old = analysis?.report ?: return@delete
            val gone = paths.filterTo(HashSet()) { !File(it).exists() }
            fun keep(items: List<StorageAnalyzer.Item>) = items.filter { it.path !in gone }
            val next = StorageAnalyzer.Report()
            next.largest += keep(old.largest); next.recent += keep(old.recent)
            next.emptyFolders += keep(old.emptyFolders); next.leftovers += keep(old.leftovers)
            next.duplicates += old.duplicates.map(::keep).filter { it.size > 1 }
            next.folders += old.folders
            next.bytes = old.bytes; next.files = old.files; next.unreadable = old.unreadable; next.truncated = old.truncated
            analysis = analysis?.copy(report = next)
        }
    }

    fun compare(content: Boolean) {
        val left = getTab(leftId) ?: return
        val right = getTab(rightId) ?: return
        if (!dual || left.category != null || right.category != null) { tell("Abre una carpeta en cada panel"); return }
        if (needsLocal(listOf(File(left.path), File(right.path)))) return
        compareJob?.cancel()
        comparison = Comparison(left.path, right.path, content, running = true)
        compareJob = viewModelScope.launch {
            try {
                val entries = withContext(Dispatchers.IO) {
                    FolderCompare.compare(File(left.path), File(right.path), content, readerProgress(this) { _, name -> comparison = comparison?.copy(current = name) })
                }
                comparison = comparison?.copy(running = false, entries = entries)
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { comparison = comparison?.copy(running = false, error = e.message ?: "No se pudo comparar") }
        }
    }
    fun closeComparison() { compareJob?.cancel(); comparison = null }
    /** Copy what one side lacks. Existing files, even different ones, are never touched. */
    fun copyMissing(toRight: Boolean) {
        val c = comparison ?: return
        val state = if (toRight) FolderCompare.State.ONLY_LEFT else FolderCompare.State.ONLY_RIGHT
        val from = if (toRight) c.left else c.right
        val to = if (toRight) c.right else c.left
        val missing = c.entries.filter { it.state() == state }
        if (missing.isEmpty()) return
        runTask("Copiando faltantes", missing.size, onEnd = { compare(c.content) }) { p, done ->
            missing.forEach { entry ->
                p.check()
                val target = File(to, entry.relative()).parentFile ?: throw IOException("Destino no válido")
                if (File(target, File(entry.relative()).name).exists()) throw IOException("La carpeta de destino cambió; vuelve a comparar")
                FileEngine.copy(File(from, entry.relative()), target, p); done()
            }
        }
    }

    fun loadCleanup() {
        viewModelScope.launch {
            val items = trashItems
            cleanup = withContext(Dispatchers.IO) {
                fun size(file: File) = runCatching { FileEngine.size(file, FileEngine.NONE) }.getOrDefault(0L)
                Cleanup(size(getApplication<Application>().cacheDir), items.filter { it.available }.associate { it.stored to size(File(it.stored)) })
            }
        }
    }
    fun closeCleanup() { cleanup = null }
    fun clearCache() {
        runTask("Vaciando caché de Nexo", 1, cancellable = false, onEnd = ::loadCleanup) { p, done ->
            getApplication<Application>().cacheDir.listFiles()?.forEach { FileEngine.delete(it, p) }
            done()
        }
    }

    fun loadTracks() {
        viewModelScope.launch {
            tracks = try { withContext(Dispatchers.IO) { MediaCatalog.tracks(getApplication(), permitted, File(workspace)) } }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { tell(e.message ?: "No se pudo leer la biblioteca"); emptyList() }
        }
    }
    /** Play a file with the other audio shown around it as the queue. */
    fun playAudio(item: FileItem, around: List<FileItem>) {
        val queue = around.filter { !it.directory && Category.AUDIO.accepts(it.name) }.ifEmpty { listOf(item) }
        val known = tracks.orEmpty().associateBy { it.path }
        audio.play(queue.map { known[it.path] ?: MediaCatalog.track(it.file) }, queue.indexOfFirst { it.path == item.path }.coerceAtLeast(0))
    }
    fun playVideo(item: FileItem) { audio.pause(); videoPosition = 0; video = item }
    fun closeVideo() { video = null }

    fun edit(file: File) {
        if (needsLocal(listOf(file))) return
        viewModelScope.launch {
            try {
                val document = withContext(Dispatchers.IO) { TextDocument.open(file) }
                editorText = document.text
                editor = Editor(document)
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { tell(e.message ?: "No se pudo abrir el editor") }
        }
    }
    val editorDirty: Boolean get() = editor?.let { it.document.text != editorText } ?: false
    fun saveEditor(force: Boolean = false) {
        val current = editor ?: return
        if (current.saving) return
        val text = editorText
        editor = current.copy(saving = true, conflict = false)
        viewModelScope.launch {
            try {
                // Finish writing even if the screen goes away.
                val saved = withContext(NonCancellable + Dispatchers.IO) { current.document.save(text, force) }
                editor = Editor(saved)
                tell("Guardado"); reloadAll()
            } catch (_: TextDocument.Conflict) { editor = current.copy(conflict = true) }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { editor = current; tell("No se guardó: " + (e.message ?: "error de almacenamiento")) }
        }
    }
    fun dismissConflict() { editor = editor?.copy(conflict = false) }
    fun closeEditor() { editor = null; editorText = "" }

    private companion object {
        const val NETWORK = "Red"
        val PROCESS_START = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime() + android.os.Process.getStartElapsedRealtime()
    }
}
