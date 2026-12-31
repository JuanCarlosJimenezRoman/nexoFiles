package com.nexofiles.app.ui

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexofiles.app.BuildConfig
import com.nexofiles.app.core.*
import java.io.File
import java.text.DateFormat
import java.util.Date

private data class NameRequest(val title: String, val initial: String, val hint: String, val submit: (String) -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexoApp(vm: BrowserViewModel, requestPermission: () -> Unit, openLocal: (File) -> Unit, shareLocal: (File) -> Unit, openSettings: (String) -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    var showPlaces by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }
    var deleteFiles by remember { mutableStateOf<List<File>?>(null) }
    var preview by remember { mutableStateOf<FileItem?>(null) }
    var info by remember { mutableStateOf<FileItem?>(null) }
    var context by remember { mutableStateOf<Pair<Int, FileItem>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var trashOpen by remember { mutableStateOf(false) }
    var emptyTrashConfirm by remember { mutableStateOf(false) }
    val open: (File) -> Unit = { vm.withLocal(it, openLocal) }
    val share: (File) -> Unit = { vm.withLocal(it, shareLocal) }
    var serverDialog by remember { mutableStateOf<Pair<Server?, Unit>?>(null) }
    val editServer: (Server?) -> Unit = { serverDialog = it to Unit }
    var library by remember { mutableStateOf(false) }
    var metrics by remember { mutableStateOf(false) }
    var sidebar by rememberSaveable { mutableStateOf(true) }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.useBackdropPicture(uri) }

    LaunchedEffect(vm.message) {
        vm.message?.let { message -> snackbar.showSnackbar(message, duration = SnackbarDuration.Short); vm.consumeMessage(message) }
    }
    BackHandler(enabled = !vm.home) { if (!vm.back(vm.focused)) vm.showHome() }

    fun rename(files: List<File>) {
        if (files.isEmpty()) return
        nameRequest = if (files.size == 1) NameRequest("Cambiar nombre", files.first().name, "Nombre completo") { vm.rename(files, it) }
        else NameRequest("Renombrar ${files.size} elementos", "Archivo", "Prefijo; se añadirá _001, _002… y extensión") { vm.rename(files, it) }
    }
    fun archive(files: List<File>) {
        if (files.isNotEmpty()) nameRequest = NameRequest("Crear archivo ZIP", "Archivo.zip", "Se guardará en la carpeta actual") { vm.compress(files, it) }
    }
    fun selectOnly(id: Int, item: FileItem) {
        vm.selectTab(id); vm.clearSelection(id); vm.toggleSelect(id, item.path)
    }
    fun newItem(directory: Boolean) {
        nameRequest = NameRequest(if (directory) "Nueva carpeta" else "Nuevo archivo", "", if (directory) "Nombre de la carpeta" else "Nombre con extensión (opcional)") { vm.create(it, directory) }
    }

    val colors = MaterialTheme.colorScheme
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = Color.Transparent, contentColor = colors.onSurface) { inset ->
        // The strip of tabs and the tools draw behind the status bar; the rest stays clear of the system bars.
        val direction = LocalLayoutDirection.current
        val sides = PaddingValues(start = inset.calculateStartPadding(direction), end = inset.calculateEndPadding(direction), bottom = inset.calculateBottomPadding())
        BoxWithConstraints(Modifier.fillMaxSize().padding(sides).consumeWindowInsets(sides)) {
            val wide = maxWidth >= 820.dp
            val paneWidth = if (wide && sidebar) maxWidth - 241.dp else maxWidth
            val actions: @Composable () -> Unit = {
                ActionBar(vm, wide, onNew = ::newItem, onRename = { rename(vm.selectedFiles()) }, onZip = { archive(vm.selectedFiles()) },
                    onShare = { vm.selectedFiles().firstOrNull()?.let(share) }, onDelete = { deleteFiles = vm.selectedFiles() })
            }
            Column(Modifier.fillMaxSize()) {
                TabStrip(vm, onPlaces = { if (wide) sidebar = !sidebar else showPlaces = true }) {
                    IconButton(onClick = vm::toggleDual) { Icon(Icons.Outlined.ViewColumn, "Doble panel", tint = if (vm.dual) colors.primary else LocalContentColor.current) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Más opciones") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Actualizar") }, leadingIcon = { Icon(Icons.Outlined.Refresh, null) }, onClick = { menu = false; vm.refresh() })
                        DropdownMenuItem(text = { Text(if (vm.hidden) "Ocultar archivos ocultos" else "Mostrar archivos ocultos") }, leadingIcon = { Icon(Icons.Outlined.Visibility, null) }, onClick = { menu = false; vm.toggleHidden() })
                        DropdownMenuItem(text = { Text("Seleccionar todo") }, leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, onClick = { menu = false; vm.selectAll() })
                        DropdownMenuItem(text = { Text("Restaurar último eliminado") }, leadingIcon = { Icon(Icons.Outlined.Undo, null) }, onClick = { menu = false; vm.undoLastTrash() })
                        DropdownMenuItem(text = { Text("Papelera (${vm.trashItems.size})") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; trashOpen = true })
                        DropdownMenuItem(text = { Text("Analizar almacenamiento") }, leadingIcon = { Icon(Icons.Outlined.PieChart, null) }, onClick = { menu = false; vm.analyze() })
                        DropdownMenuItem(text = { Text("Comparar paneles") }, enabled = vm.dual, leadingIcon = { Icon(Icons.Outlined.Compare, null) }, onClick = { menu = false; vm.compare(false) })
                        DropdownMenuItem(text = { Text("Biblioteca de audio") }, leadingIcon = { Icon(Icons.Outlined.LibraryMusic, null) }, onClick = { menu = false; library = true })
                        DropdownMenuItem(text = { Text("Limpieza") }, leadingIcon = { Icon(Icons.Outlined.CleaningServices, null) }, onClick = { menu = false; vm.loadCleanup() })
                        DropdownMenuItem(text = { Text("Configuración") }, leadingIcon = { Icon(Icons.Outlined.Settings, null) }, onClick = { menu = false; settings = true })
                    }
                    }
                }
                Row(Modifier.weight(1f)) {
                    if (wide && sidebar) {
                        PlacesPanel(vm, Modifier.width(240.dp).fillMaxHeight(), requestPermission, editServer, { trashOpen = true }, { settings = true }) { path -> vm.navigate(vm.focused, path) }
                        VerticalDivider(color = colors.hairline)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (!vm.permitted && !vm.home) Row(Modifier.fillMaxWidth().background(colors.glass).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, null, Modifier.size(20.dp), tint = colors.primary)
                            Text("Ahora estás en el espacio privado de Nexo.", Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = requestPermission) { Text("Permitir acceso") }
                        }
                        if (vm.home) HomeScreen(vm, Modifier.weight(1f), requestPermission, onTrash = { trashOpen = true }, onLibrary = { library = true })
                        else {
                            val left = vm.getTab(vm.leftId)
                            val right = vm.getTab(vm.rightId)
                            val onItem: (Int, FileItem) -> Unit = { id, item ->
                                vm.selectTab(id)
                                val tab = vm.getTab(id)
                                if (tab?.selected?.isNotEmpty() == true) vm.toggleSelect(id, item.path)
                                else if (item.directory) vm.navigate(id, item.path)
                                else vm.withLocal(item.file) { file ->
                                    val remote = file.path != item.path
                                    val shown = if (remote) FileItem(file.path, file.name, false, file.length(), file.lastModified()) else item
                                    if (Category.AUDIO.accepts(item.name)) vm.playAudio(shown, if (remote) emptyList() else tab?.entries.orEmpty())
                                    else if (Category.VIDEOS.accepts(item.name)) vm.playVideo(shown)
                                    else preview = shown
                                }
                            }
                            val onContext: (Int, FileItem) -> Unit = { id, item -> vm.selectTab(id); context = id to item }
                            if (vm.dual && left != null && right != null) {
                                if (wide) { actions(); HorizontalDivider(color = colors.hairline) }
                                if (paneWidth >= 690.dp) Row(Modifier.weight(1f).fillMaxWidth()) {
                                    key(left.id) { BrowserPane(vm, left, Modifier.weight(1f).fillMaxHeight(), onItem, onContext) }
                                    VerticalDivider(color = colors.hairline)
                                    key(right.id) { BrowserPane(vm, right, Modifier.weight(1f).fillMaxHeight(), onItem, onContext) }
                                } else Column(Modifier.weight(1f).fillMaxWidth()) {
                                    key(left.id) { BrowserPane(vm, left, Modifier.weight(1f).fillMaxWidth(), onItem, onContext) }
                                    HorizontalDivider(color = colors.hairline)
                                    key(right.id) { BrowserPane(vm, right, Modifier.weight(1f).fillMaxWidth(), onItem, onContext) }
                                }
                            } else if (left != null) key(left.id) { BrowserPane(vm, left, Modifier.weight(1f).fillMaxWidth(), onItem, onContext, if (wide) actions else null) }
                            else Spacer(Modifier.weight(1f))
                        }
                        MiniPlayer(vm.audio)
                        OperationPanel(vm)
                        if (!vm.home && !wide) { HorizontalDivider(color = colors.hairline); actions() }
                    }
                }
            }
            if (library) AudioLibrary(vm) { library = false }
            vm.analysis?.let { AnalysisScreen(vm, it) }
            vm.comparison?.let { ComparisonScreen(vm, it) }
            vm.cleanup?.let { CleanupScreen(vm, it, openSettings) }
            vm.editor?.let { EditorScreen(vm, it) }
        }
    }
    vm.video?.let { item -> key(item.path) { VideoScreen(vm, item) { vm.closeVideo(); open(item.file) } } }
    vm.passwordRequest?.let { request -> PasswordDialog(vm, request) }
    serverDialog?.let { (server, _) -> ServerDialog(vm, server) { serverDialog = null } }
    if (metrics) MetricsDialog { metrics = false }
    if (showPlaces) ModalBottomSheet(onDismissRequest = { showPlaces = false }) {
        PlacesPanel(vm, Modifier.fillMaxWidth(), requestPermission, { showPlaces = false; editServer(it) }, { showPlaces = false; trashOpen = true }, { showPlaces = false; settings = true }, { showPlaces = false }) { path -> vm.navigate(vm.focused, path); showPlaces = false }
    }
    if (trashOpen) AlertDialog(onDismissRequest = { trashOpen = false }, title = { Text("Papelera · ${vm.trashItems.size}") }, text = {
        if (vm.trashItems.isEmpty()) Text("No hay elementos en la papelera.")
        else Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            vm.trashItems.asReversed().forEach { item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(File(item.original).name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.original, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (item.available) TextButton(onClick = { vm.restore(item) }, enabled = vm.status == null) { Text("Restaurar") }
                    else Text("No disponible", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }, confirmButton = { if (vm.trashItems.isNotEmpty()) TextButton(onClick = { emptyTrashConfirm = true }) { Text("Vaciar") } }, dismissButton = { TextButton(onClick = { trashOpen = false }) { Text("Cerrar") } })
    if (emptyTrashConfirm) AlertDialog(onDismissRequest = { emptyTrashConfirm = false }, title = { Text("Vaciar papelera") }, text = { Text("Se eliminarán permanentemente ${vm.trashItems.size} elementos.") }, confirmButton = { TextButton(onClick = { emptyTrashConfirm = false; trashOpen = false; vm.forgetMissing(); vm.purgeTrash(vm.trashItems) }) { Text("Eliminar permanentemente") } }, dismissButton = { TextButton(onClick = { emptyTrashConfirm = false }) { Text("Cancelar") } })
    if (settings) AlertDialog(onDismissRequest = { settings = false }, title = { Text("Configuración") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Apariencia", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Sistema", "Claro", "Oscuro").forEach { mode -> FilterChip(selected = vm.darkMode == mode, onClick = { vm.setTheme(mode) }, label = { Text(mode) }) }
            }
            Text("Color de acento", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) { ACCENTS.forEachIndexed { index, label -> FilterChip(selected = vm.accent == index, onClick = { vm.chooseAccent(index) }, label = { Text(label) }) } }
            Text("Fondo de la app", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                BackdropMode.entries.forEach { mode ->
                    FilterChip(selected = vm.backdrop == mode, label = { Text(mode.label) }, onClick = {
                        if (mode == BackdropMode.PICTURE) pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else vm.chooseBackdrop(mode)
                    })
                }
            }
            if (vm.backdrop == BackdropMode.WALLPAPER && !vm.permitted) Text("Android solo deja ver tu fondo de pantalla con el acceso a todos los archivos. Mientras tanto se usa Atardecer.", style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Archivos ocultos", Modifier.weight(1f)); Switch(checked = vm.hidden, onCheckedChange = { vm.toggleHidden() })
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Tamaños de carpetas", Modifier.weight(1f)); Switch(checked = vm.folderSizes, onCheckedChange = { vm.toggleFolderSizes() }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Filas compactas", Modifier.weight(1f)); Switch(checked = vm.compact, onCheckedChange = { vm.toggleCompact() }) }
            TextButton(onClick = { settings = false; metrics = true }) { Text("Ver mediciones de rendimiento") }
            Text("Nexo Files ${BuildConfig.VERSION_NAME} · Solo usa la red para tus carpetas de red\nNo incluye anuncios ni telemetría.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { settings = false }) { Text("Cerrar") } })

    nameRequest?.let { req ->
        var value by remember(req) { mutableStateOf(req.initial) }
        val valid = value.isNotBlank() && value != "." && value != ".." && '/' !in value && '\\' !in value
        AlertDialog(onDismissRequest = { nameRequest = null }, title = { Text(req.title) }, text = {
            OutlinedTextField(value, { value = it }, label = { Text(req.hint) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = {
                    if(valid) { nameRequest = null; req.submit(value) }
                }))
        }, confirmButton = { Button(enabled = valid, onClick = { nameRequest = null; req.submit(value) }) { Text("Aceptar") } },
            dismissButton = { TextButton(onClick = { nameRequest = null }) { Text("Cancelar") } })
    }
    deleteFiles?.let { files ->
        AlertDialog(onDismissRequest = { deleteFiles = null }, title = { Text(if (files.any { NetworkPlaces.isRemote(it.path) }) "¿Eliminar del servidor?" else "¿Enviar a la papelera?") }, text = {
            Text(if (files.any { NetworkPlaces.isRemote(it.path) }) "Se borrarán ${files.size} elemento(s) del servidor de forma permanente. No pasan por la papelera de Nexo."
                else "Se enviarán ${files.size} elemento(s) a la papelera. Podrás restaurarlos mientras no vacíes la papelera.")
        }, confirmButton = { Button(onClick = { deleteFiles = null; vm.delete(files) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text(if (files.any { NetworkPlaces.isRemote(it.path) }) "Eliminar" else "Enviar a papelera") } },
            dismissButton = { TextButton(onClick = { deleteFiles = null }) { Text("Cancelar") } })
    }
    context?.let { (id, item) ->
        val remote = NetworkPlaces.isRemote(item.path)
        ModalBottomSheet(onDismissRequest = { context = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                Row(Modifier.padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FileGlyph(item, 48)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (item.directory) "Carpeta" else formatBytes(item.length), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (item.directory) {
                    MenuAction("Abrir en pestaña nueva", Icons.Outlined.OpenInNew) { context = null; vm.addTab(item.path) }
                    MenuAction(if (item.path in vm.favorites) "Quitar de favoritos" else "Añadir a favoritos", Icons.Outlined.StarBorder) { context = null; vm.toggleFavorite(item.path) }
                    if (!remote) MenuAction("Calcular tamaño", Icons.Outlined.Info) { context = null; vm.measureFolder(item.file) }
                } else {
                    MenuAction("Vista rápida", Icons.Outlined.Visibility) { context = null; vm.withLocal(item.file) { preview = if (remote) FileItem(it.path, it.name, false, it.length(), it.lastModified()) else item } }
                    MenuAction("Abrir con", Icons.Outlined.OpenInNew) { context = null; open(item.file) }
                    MenuAction("Compartir", Icons.Outlined.Share) { context = null; share(item.file) }
                    if (!remote && Category.AUDIO.accepts(item.name)) MenuAction("Reproducir", Icons.Outlined.PlayArrow) { context = null; vm.playAudio(item, listOf(item)) }
                    if (!remote && Category.VIDEOS.accepts(item.name)) MenuAction("Reproducir", Icons.Outlined.PlayArrow) { context = null; vm.playVideo(item) }
                    if (!remote && item.editable) MenuAction("Editar texto", Icons.Outlined.EditNote) { context = null; vm.edit(item.file) }
                    if (!remote && FileEngine.isArchive(item.name)) MenuAction("Extraer archivo", Icons.Outlined.Unarchive) { context = null; vm.extract(item.file) }
                }
                MenuAction("Copiar", Icons.Outlined.ContentCopy) { context = null; selectOnly(id, item); vm.copyToClipboard(false) }
                MenuAction("Cortar", Icons.Outlined.ContentCut) { context = null; selectOnly(id, item); vm.copyToClipboard(true) }
                MenuAction("Cambiar nombre", Icons.Outlined.Edit) { context = null; rename(listOf(item.file)) }
                if (!remote) MenuAction("Comprimir ZIP", Icons.Outlined.Archive) { context = null; archive(listOf(item.file)) }
                MenuAction("Propiedades", Icons.Outlined.Info) { context = null; info = item }
                MenuAction("Eliminar", Icons.Outlined.Delete, error = true, { context = null; deleteFiles = listOf(item.file) })
            }
        }
    }
    preview?.let { item ->
        PreviewDialog(item, { preview = null }, { open(item.file) }, { share(item.file) }, { preview = null; vm.extract(item.file) }, { preview = null; vm.edit(item.file) })
    }
    info?.let { item ->
        AlertDialog(onDismissRequest = { info = null }, title = { Text("Propiedades") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.name, fontWeight = FontWeight.Bold)
                Text(if(item.directory) "Carpeta" else "Tamaño: ${formatBytes(item.length)}")
                Text("Modificado: " + DateFormat.getDateTimeInstance().format(Date(item.modified)))
                Text(item.path, style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { info = null }) { Text("Cerrar") } })
    }
}

/** Tabs, over a darker strip that reaches the top of the screen. */
@Composable
private fun TabStrip(vm: BrowserViewModel, onPlaces: () -> Unit, trailing: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(colors.surface.copy(alpha = .72f)).statusBarsPadding().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPlaces) { Icon(Icons.Outlined.ViewSidebar, "Ubicaciones") }
        IconButton(onClick = vm::showHome) { Icon(Icons.Outlined.Home, "Inicio", tint = if (vm.home) colors.primary else LocalContentColor.current) }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            vm.tabs.forEach { tab ->
                val selected = tab.id == vm.focused && !vm.home
                val visible = !vm.home && (tab.id == vm.leftId || vm.dual && tab.id == vm.rightId)
                Row(Modifier.widthIn(min = 112.dp, max = 220.dp).height(38.dp).clip(RoundedCornerShape(10.dp)).background(if (visible) colors.onSurface.copy(alpha = if (selected) .12f else .06f) else Color.Transparent)
                    .clickable { vm.selectTab(tab.id) }.padding(start = 11.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(18.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
                    Text(vm.title(tab), Modifier.weight(1f, fill = false).padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge, color = if (selected) colors.onSurface else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (vm.tabs.size > 1) IconButton(onClick = { vm.closeTab(tab.id) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, "Cerrar pestaña", Modifier.size(16.dp)) }
                }
            }
            IconButton(onClick = { vm.addTab() }) { Icon(Icons.Outlined.Add, "Nueva pestaña") }
        }
        trailing()
    }
}

/** Actions on the focused folder. Those that need a selection stay visible but disabled without one. */
@Composable
private fun ActionBar(vm: BrowserViewModel, wide: Boolean, onNew: (Boolean) -> Unit, onRename: () -> Unit, onZip: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val free = vm.status == null
    val count = vm.active.selected.size
    val some = free && count > 0
    val folder = vm.active.category == null
    val remote = NetworkPlaces.isRemote(vm.active.path) && folder
    var create by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            // On a phone the actions on the selection need the room.
            if (wide || count == 0) Box {
                TextButton(onClick = { create = true }, enabled = free && folder, colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                    Icon(Icons.Outlined.AddCircleOutline, null, Modifier.size(20.dp), tint = if (free && folder) colors.primary else LocalContentColor.current)
                    Text("Nuevo", Modifier.padding(start = 7.dp, end = 3.dp)); Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
                DropdownMenu(expanded = create, onDismissRequest = { create = false }) {
                    DropdownMenuItem(text = { Text("Carpeta") }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) }, onClick = { create = false; onNew(true) })
                    DropdownMenuItem(text = { Text("Archivo vacío") }, leadingIcon = { Icon(Icons.Outlined.NoteAdd, null) }, onClick = { create = false; onNew(false) })
                }
            }
            VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp), color = colors.hairline)
            vm.clipboard?.let { clip ->
                TextButton(onClick = { vm.paste() }, enabled = free && folder) { Icon(Icons.Outlined.ContentPasteGo, null, Modifier.size(20.dp)); Text("Pegar ${clip.paths.size}", Modifier.padding(start = 6.dp)) }
                Action("Vaciar portapapeles", Icons.Outlined.Close, free, vm::clearClipboard)
            }
            Action("Cortar", Icons.Outlined.ContentCut, some, { vm.copyToClipboard(true) })
            Action("Copiar", Icons.Outlined.ContentCopy, some, { vm.copyToClipboard(false) })
            Action("Renombrar", Icons.Outlined.DriveFileRenameOutline, some, onRename)
            Action("Compartir", Icons.Outlined.Share, some && count == 1, onShare)
            Action("Eliminar", Icons.Outlined.Delete, some, onDelete)
            if (!remote) Action("Comprimir ZIP", Icons.Outlined.Archive, some, onZip)
            if (vm.dual) {
                Action("Copiar al otro panel", Icons.Outlined.FileCopy, some, { vm.transferOther(false) })
                Action("Mover al otro panel", Icons.Outlined.DriveFileMove, some, { vm.transferOther(true) })
            }
            val favorite = vm.active.path in vm.favorites
            Action("Favorito", if (favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, folder, { vm.toggleFavorite(vm.active.path) }, tint = if (favorite) colors.primary else null)
        }
        if (count > 0) {
            VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp), color = colors.hairline)
            Text("$count", Modifier.semantics { contentDescription = "$count seleccionados" }.padding(horizontal = 6.dp), color = colors.primary, fontWeight = FontWeight.SemiBold)
            Action("Seleccionar todo", Icons.Outlined.SelectAll, true, { vm.selectAll() })
            Action("Limpiar selección", Icons.Outlined.Close, true, { vm.clearSelection() })
        }
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, enabled: Boolean, action: () -> Unit, tint: Color? = null) {
    IconButton(onClick = action, enabled = enabled, modifier = Modifier.size(46.dp)) { Icon(icon, label, Modifier.size(21.dp), tint = tint ?: LocalContentColor.current) }
}

@Composable
private fun MenuAction(label: String, icon: ImageVector, error: Boolean = false, action: () -> Unit) {
    val color = if(error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 22.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.width(16.dp))
        Text(label, color = color)
    }
}

@Composable
private fun PlacesPanel(vm: BrowserViewModel, modifier: Modifier, requestPermission: () -> Unit, editServer: (Server?) -> Unit, openTrash: () -> Unit, openSettings: () -> Unit, onHome: () -> Unit = {}, navigate: (String) -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        NavigationItem("Inicio", Icons.Outlined.Home, vm.home) { vm.showHome(); onHome() }
        SectionLabel("Unidades")
        vm.places.filterNot { NetworkPlaces.isRemote(it.path) }.forEachIndexed { index, place ->
            NavigationItem(place.label, if(index == 0 && vm.permitted) Icons.Outlined.Storage else Icons.Outlined.Folder, !vm.home && vm.active.path == place.path) { navigate(place.path) }
            val space = vm.capacity
            if (space != null && space.first > 0 && (vm.rootFor(vm.active.path)?.takeUnless(NetworkPlaces::isRemote) ?: vm.places.first().path) == place.path) Column(Modifier.padding(start = 42.dp, end = 10.dp, bottom = 6.dp)) {
                LinearProgressIndicator(progress = { ((space.first - space.second).toFloat() / space.first).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.dp), trackColor = MaterialTheme.colorScheme.hairline, gapSize = 0.dp, drawStopIndicator = {})
                Text("${formatBytes(space.second)} libres de ${formatBytes(space.first)}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (vm.permitted) {
            val primary = vm.places.first().path
            SectionLabel("Acceso rápido")
            listOf(Triple("Descargas", "Download", Icons.Outlined.Download), Triple("Documentos", "Documents", Icons.Outlined.Description),
                Triple("Imágenes", "Pictures", Icons.Outlined.Image), Triple("Cámara", "DCIM", Icons.Outlined.CameraAlt),
                Triple("Música", "Music", Icons.Outlined.MusicNote), Triple("Videos", "Movies", Icons.Outlined.Movie)).forEach { (label, folder, icon) ->
                val path = "$primary/$folder"
                NavigationItem(label, icon, !vm.home && vm.active.path == path) { navigate(path) }
            }
        } else TextButton(onClick = requestPermission) { Text("Permitir acceso al dispositivo") }
        SectionLabel("Red")
        vm.servers.forEach { server ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { NavigationItem(server.name, Icons.Outlined.Dns, !vm.home && vm.active.path == server.path) { navigate(server.path) } }
                IconButton(onClick = { editServer(server) }) { Icon(Icons.Outlined.Edit, "Editar ${server.name}", Modifier.size(18.dp)) }
            }
        }
        NavigationItem("Añadir carpeta de red", Icons.Outlined.Add, false) { editServer(null) }
        SectionLabel("Favoritos")
        if(vm.favorites.isEmpty()) Text("Usa la estrella para guardar una carpeta.", Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        vm.favorites.sorted().forEach { path ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { NavigationItem(vm.title(path), Icons.Outlined.StarBorder, !vm.home && vm.active.path == path) { navigate(path) } }
                IconButton(onClick = { vm.toggleFavorite(path) }) { Icon(Icons.Outlined.Close, "Quitar favorito", Modifier.size(18.dp)) }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.hairline)
        NavigationItem("Papelera", Icons.Outlined.Delete, false, openTrash)
        NavigationItem("Configuración", Icons.Outlined.Settings, false, openSettings)
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun NavigationItem(label: String, icon: ImageVector, active: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (active) MaterialTheme.colorScheme.highlight else Color.Transparent).clickable(onClick = action).padding(vertical = 11.dp, horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BrowserPane(vm: BrowserViewModel, tab: BrowserTab, modifier: Modifier, onItem: (Int, FileItem) -> Unit, onContext: (Int, FileItem) -> Unit, toolbar: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val active = tab.id == vm.focused
    var sortMenu by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val columns = maxWidth >= 620.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (vm.dual) Text(if (tab.id == vm.leftId) "A" else "B", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(if (active) colors.primary else colors.glass).clickable { vm.selectTab(tab.id) }.padding(horizontal = 10.dp, vertical = 5.dp),
                    fontWeight = FontWeight.Bold, color = if (active) colors.onPrimary else colors.onSurfaceVariant)
                IconButton(onClick = { vm.selectTab(tab.id); vm.back(tab.id) }, enabled = tab.category != null || tab.back.isNotEmpty() || tab.query.isNotEmpty() || tab.selected.isNotEmpty()) { Icon(Icons.Outlined.ArrowBack, "Atrás") }
                if (columns) IconButton(onClick = { vm.selectTab(tab.id); vm.forward(tab.id) }, enabled = tab.category == null && tab.forward.isNotEmpty()) { Icon(Icons.Outlined.ArrowForward, "Avanzar") }
                IconButton(onClick = { vm.selectTab(tab.id); vm.up(tab.id) }, enabled = tab.category == null && vm.rootFor(tab.path) != tab.path) { Icon(Icons.Outlined.ArrowUpward, "Subir carpeta") }
                if (columns) IconButton(onClick = { vm.selectTab(tab.id); vm.refresh(tab.id) }) { Icon(Icons.Outlined.Refresh, "Actualizar") }
                Row(Modifier.weight(1f).height(42.dp).clip(CircleShape).background(colors.glass).border(1.dp, colors.hairline, CircleShape).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tab.category == null) Breadcrumbs(vm, tab, Modifier.weight(1f))
                    else Text(vm.title(tab), Modifier.weight(1f).clickable { vm.selectTab(tab.id) }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { vm.selectTab(tab.id); searchVisible = !searchVisible; if(!searchVisible) vm.search(tab.id, "", false) }) { Icon(Icons.Outlined.Search, "Buscar", Modifier.size(21.dp)) }
                }
                Box {
                    IconButton(onClick = { vm.selectTab(tab.id); sortMenu = true }) { Icon(Icons.Outlined.Sort, "Orden y vista") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        Sort.entries.forEach { s ->
                            DropdownMenuItem(text = { Text(s.label) }, trailingIcon = { if (vm.sort == s) Icon(Icons.Outlined.Check, null) }, onClick = { sortMenu = false; vm.changeSort(s) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text(if (vm.grid) "Vista de lista" else "Vista de cuadrícula") }, leadingIcon = { Icon(if(vm.grid) Icons.Outlined.List else Icons.Outlined.GridView, null) }, onClick = { sortMenu = false; vm.toggleGrid() })
                        DropdownMenuItem(text = { Text("Avanzar") }, enabled = tab.forward.isNotEmpty(), onClick = { sortMenu = false; vm.forward(tab.id) })
                        DropdownMenuItem(text = { Text("Actualizar") }, onClick = { sortMenu = false; vm.refresh(tab.id) })
                    }
                }
            }
            HorizontalDivider(color = colors.hairline)
            if (toolbar != null) { toolbar(); HorizontalDivider(color = colors.hairline) }
            if (searchVisible || tab.query.isNotEmpty()) {
                OutlinedTextField(value = tab.query, onValueChange = { vm.selectTab(tab.id); vm.search(tab.id, it, tab.recursive) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Buscar archivos por nombre") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = { IconButton(onClick = { vm.search(tab.id, "", false) }) { Icon(Icons.Outlined.Close, "Borrar búsqueda") } })
                if (tab.category == null) FilterChip(selected = tab.recursive, onClick = { vm.search(tab.id, tab.query, !tab.recursive) }, label = { Text("Incluir subcarpetas") })
            }
            if (columns && !vm.grid) { ColumnTitles(vm); HorizontalDivider(color = colors.hairline) }
            if(tab.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), trackColor = Color.Transparent)
            tab.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp)) }
            if(tab.truncated) Text("Límite de exploración alcanzado; acota la búsqueda.", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
            if (tab.entries.isEmpty() && !tab.loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if(tab.query.isNotBlank()) Icons.Outlined.Search else Icons.Outlined.FolderOpen, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.outline)
                        Text(if(tab.error != null) "Ubicación no disponible" else if(tab.query.isNotBlank()) "Sin coincidencias" else if (tab.category != null) (if (vm.permitted) "No hay elementos de este tipo" else "Permite el acceso para ver los del dispositivo") else "Carpeta vacía", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if(vm.grid) {
                LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 105.dp), modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tab.entries, key = { it.path }) { item ->
                        GridFile(item, item.path in tab.selected, { onItem(tab.id, item) }, { vm.toggleSelect(tab.id, item.path) }, { onContext(tab.id, item) })
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    items(tab.entries, key = { it.path }) { item ->
                        FileRow(item, item.path in tab.selected, tab.recursive || tab.category != null, { onItem(tab.id, item) }, { vm.toggleSelect(tab.id, item.path) }, { onContext(tab.id, item) }, vm.compact, columns)
                    }
                }
            }
            HorizontalDivider(color = colors.hairline)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if(tab.loading) "Cargando…" else "${tab.entries.size} elementos", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(vm.sort.label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun Breadcrumbs(vm: BrowserViewModel, tab: BrowserTab, modifier: Modifier) {
    val root = vm.rootFor(tab.path) ?: tab.path
    val components = tab.path.removePrefix(root).trim('/').split('/').filter { it.isNotEmpty() }
    val scroll = rememberScrollState()
    LaunchedEffect(tab.path) { scroll.scrollTo(scroll.maxValue) }
    val style = MaterialTheme.typography.bodyMedium
    Row(modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun crumb(text: String, target: String, last: Boolean) = Text(text, Modifier.clickable { vm.selectTab(tab.id); vm.navigate(tab.id, target) }.padding(vertical = 10.dp), maxLines = 1, style = style,
            fontWeight = if (last) FontWeight.SemiBold else null, color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        crumb(vm.title(root), root, components.isEmpty())
        var path = root
        components.forEachIndexed { index, name ->
            path += "/$name"
            Icon(Icons.Outlined.ChevronRight, null, Modifier.padding(horizontal = 4.dp).size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            crumb(name, path, index == components.lastIndex)
        }
    }
}

private val DATE_WIDTH = 158.dp
private val TYPE_WIDTH = 112.dp
private val SIZE_WIDTH = 92.dp

@Composable
private fun ColumnTitles(vm: BrowserViewModel) {
    @Composable fun title(text: String, sort: Sort, modifier: Modifier) = Row(modifier.clickable { vm.changeSort(if (sort == Sort.NAME && vm.sort == Sort.NAME) Sort.NAME_DESC else sort) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        val on = vm.sort == sort || sort == Sort.NAME && vm.sort == Sort.NAME_DESC
        Text(text, maxLines = 1, style = MaterialTheme.typography.labelLarge, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (on) Icon(if (vm.sort == Sort.NAME) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.padding(start = 4.dp).size(16.dp))
    }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        title("Nombre", Sort.NAME, Modifier.weight(1f)); title("Fecha", Sort.DATE, Modifier.width(DATE_WIDTH)); title("Tipo", Sort.TYPE, Modifier.width(TYPE_WIDTH)); title("Tamaño", Sort.SIZE, Modifier.width(SIZE_WIDTH))
    }
}

/** "hace 8 min" for today, a date for the rest. */
private fun shortDate(time: Long): String {
    val now = System.currentTimeMillis()
    return if (now - time in 0 until DateUtils.DAY_IN_MILLIS) DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
    else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))
}

@Composable
private fun FileGlyph(item: FileItem, size: Int) {
    val dark = MaterialTheme.colorScheme.isDark
    fun tint(light: Color, bright: Color) = if (dark) bright else light
    val (icon, color) = when {
        item.directory -> Icons.Outlined.Folder to MaterialTheme.colorScheme.primary
        item.ext in listOf("png", "jpg", "jpeg", "gif", "webp", "bmp") -> Icons.Outlined.Image to tint(Color(0xFF5688AC), Color(0xFF7DB6E0))
        item.ext in listOf("mp4", "mkv", "webm", "mov", "avi") -> Icons.Outlined.Movie to tint(Color(0xFF9176B7), Color(0xFFB79BE6))
        item.ext in listOf("mp3", "wav", "ogg", "m4a", "flac") -> Icons.Outlined.MusicNote to tint(Color(0xFFB87B47), Color(0xFFE3A56C))
        item.ext == "pdf" -> Icons.Outlined.PictureAsPdf to tint(Color(0xFFC46962), Color(0xFFF08A82))
        item.ext in listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz") -> Icons.Outlined.Archive to MaterialTheme.colorScheme.tertiary
        else -> Icons.Outlined.InsertDriveFile to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size((size * .66f).dp), tint = color) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(item: FileItem, selected: Boolean, showPath: Boolean, tap: () -> Unit, select: () -> Unit, more: () -> Unit, compact: Boolean = false, columns: Boolean = false) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if(selected) MaterialTheme.colorScheme.highlight else Color.Transparent)
        .combinedClickable(onClick = tap, onLongClick = select).padding(start = 6.dp, top = if (compact) 1.dp else 6.dp, bottom = if (compact) 1.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val glyph = if (columns) 32 else 42
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        if (selected) Icon(Icons.Outlined.CheckCircle, "Seleccionado", Modifier.size(glyph.dp).padding((glyph / 6).dp), tint = MaterialTheme.colorScheme.primary)
        else FileGlyph(item, glyph)
        Spacer(Modifier.width(8.dp))
        if (columns) {
            Column(Modifier.weight(1f)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                if (showPath) Text(File(item.path).parent.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted, style = MaterialTheme.typography.labelSmall)
            }
            Text(remember(item.modified) { shortDate(item.modified) }, Modifier.width(DATE_WIDTH), maxLines = 1, color = muted, style = MaterialTheme.typography.bodySmall)
            Text(if (item.directory) "Carpeta" else item.ext.uppercase().ifBlank { "Archivo" }, Modifier.width(TYPE_WIDTH), maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted, style = MaterialTheme.typography.bodySmall)
            Text(if (item.directory && item.length == 0L) "" else formatBytes(item.length), Modifier.width(SIZE_WIDTH), maxLines = 1, color = muted, style = MaterialTheme.typography.bodySmall)
        } else Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(if (showPath) File(item.path).parent.orEmpty() else if(item.directory) "Carpeta" else "${formatBytes(item.length)} · ${item.ext.uppercase().ifBlank { "Archivo" }}",
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = more, modifier = Modifier.size(44.dp)) { Icon(Icons.Outlined.MoreVert, "Opciones de ${item.name}", Modifier.size(20.dp)) }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridFile(item: FileItem, selected: Boolean, tap: () -> Unit, select: () -> Unit, more: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = if(selected) MaterialTheme.colorScheme.highlight else Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().height(118.dp).combinedClickable(onClick = tap, onLongClick = select)) {
        Column(Modifier.fillMaxSize().padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if(selected) Icon(Icons.Outlined.CheckCircle, "Seleccionado", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = more, modifier = Modifier.size(30.dp)) { Icon(Icons.Outlined.MoreVert, "Opciones de ${item.name}", Modifier.size(18.dp)) }
            }
            ThumbnailOrGlyph(item)
            Spacer(Modifier.height(5.dp))
            Text(item.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Decoded thumbnails, up to 16 MB, so that scrolling back does not decode them again. */
private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(4)
private val pictureExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
private val thumbnails = object : android.util.LruCache<String, Bitmap>(16 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = (value.allocationByteCount / 1024).coerceAtLeast(1)
}

@Composable
private fun ThumbnailOrGlyph(item: FileItem) {
    val isPicture = !item.directory && item.ext in pictureExtensions
    val cacheKey = "${item.path}|${item.modified}"
    val picture by produceState(if (isPicture) thumbnails.get(cacheKey) else null, cacheKey) {
        // Clear the previous file's picture at once when this cell is reused.
        value = thumbnails.get(cacheKey)
        value = value ?: if (!isPicture) null else withContext(thumbnailDispatcher) {
            runCatching {
                Metrics.measure<Bitmap?>("Crear miniatura") {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(item.path, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 180) sample *= 2
                    BitmapFactory.decodeFile(item.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 })
                }
            }.getOrNull()?.also { thumbnails.put(cacheKey, it) }
        }
    }
    val bitmap = picture
    if(bitmap != null) Image(bitmap.asImageBitmap(), item.name, Modifier.size(52.dp, 40.dp).clip(RoundedCornerShape(7.dp)), contentScale = ContentScale.Crop)
    else FileGlyph(item, 40)
}
