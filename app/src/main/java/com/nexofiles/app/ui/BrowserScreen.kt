package com.nexofiles.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexofiles.app.core.*
import java.io.File
import java.text.DateFormat
import java.util.Date

private data class NameRequest(val title: String, val initial: String, val hint: String, val submit: (String) -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexoApp(vm: BrowserViewModel, requestPermission: () -> Unit, open: (File) -> Unit, share: (File) -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    var showPlaces by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }
    var deleteFiles by remember { mutableStateOf<List<File>?>(null) }
    var preview by remember { mutableStateOf<FileItem?>(null) }
    var info by remember { mutableStateOf<FileItem?>(null) }
    var context by remember { mutableStateOf<Pair<Int, FileItem>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var createMenu by remember { mutableStateOf(false) }
    var trashOpen by remember { mutableStateOf(false) }
    var emptyTrashConfirm by remember { mutableStateOf(false) }
    var duplicatesOpen by remember { mutableStateOf(false) }

    LaunchedEffect(vm.message) {
        vm.message?.let { message -> snackbar.showSnackbar(message, duration = SnackbarDuration.Short); vm.consumeMessage(message) }
    }
    BackHandler(enabled = vm.active.back.isNotEmpty() || vm.active.query.isNotEmpty() || vm.active.selected.isNotEmpty()) {
        vm.back(vm.focused)
    }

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

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { inset ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(inset)) {
            val wide = maxWidth >= 820.dp
            val paneWidth = if (wide) maxWidth - 249.dp else maxWidth
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.width(248.dp).fillMaxHeight()) {
                        PlacesPanel(vm, requestPermission) { path -> vm.navigate(vm.focused, path) }
                    }
                    VerticalDivider()
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!wide) IconButton(onClick = { showPlaces = true }) { Icon(Icons.Outlined.Menu, "Ubicaciones") }
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Outlined.Folder, null, Modifier.padding(9.dp).size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Nexo Files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(if (vm.dual) "Doble panel" else "Explorador", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = vm::toggleDual) { Icon(Icons.Outlined.ViewColumn, "Doble panel", tint = if(vm.dual) MaterialTheme.colorScheme.primary else LocalContentColor.current) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Más opciones") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Actualizar") }, leadingIcon = { Icon(Icons.Outlined.Refresh, null) }, onClick = { menu = false; vm.refresh() })
                                DropdownMenuItem(text = { Text(if (vm.hidden) "Ocultar archivos ocultos" else "Mostrar archivos ocultos") }, leadingIcon = { Icon(Icons.Outlined.Visibility, null) }, onClick = { menu = false; vm.toggleHidden() })
                                DropdownMenuItem(text = { Text("Seleccionar todo") }, leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, onClick = { menu = false; vm.selectAll() })
                                DropdownMenuItem(text = { Text("Restaurar último eliminado") }, leadingIcon = { Icon(Icons.Outlined.Undo, null) }, onClick = { menu = false; vm.undoLastTrash() })
                                DropdownMenuItem(text = { Text("Papelera (${vm.trashItems.size})") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; trashOpen = true })
                                DropdownMenuItem(text = { Text("Buscar duplicados aquí") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { menu = false; duplicatesOpen = true; vm.findDuplicates() })
                                DropdownMenuItem(text = { Text("Configuración") }, leadingIcon = { Icon(Icons.Outlined.Settings, null) }, onClick = { menu = false; settings = true })
                            }
                        }
                    }
                    if (!vm.permitted) {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Acceso al dispositivo", fontWeight = FontWeight.SemiBold)
                                    Text("Ahora estás en el espacio privado de Nexo.", style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = requestPermission) { Text("Permitir") }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            vm.tabs.forEach { tab ->
                                val selected = tab.id == vm.focused
                                val visible = tab.id == vm.leftId || vm.dual && tab.id == vm.rightId
                                Surface(shape = RoundedCornerShape(11.dp), color = if (selected) MaterialTheme.colorScheme.primaryContainer else if(visible) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.widthIn(min = 104.dp, max = 195.dp).clickable { vm.selectTab(tab.id) }) {
                                    Row(Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Folder, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(7.dp))
                                        Text(vm.title(tab.path), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if(vm.tabs.size > 1) IconButton(onClick = { vm.closeTab(tab.id) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, "Cerrar pestaña", Modifier.size(16.dp)) }
                                    }
                                }
                            }
                        }
                        IconButton(onClick = { vm.addTab() }) { Icon(Icons.Outlined.Add, "Nueva pestaña") }
                    }
                    val left = vm.getTab(vm.leftId)
                    val right = vm.getTab(vm.rightId)
                    val onItem: (Int, FileItem) -> Unit = { id, item ->
                        vm.selectTab(id)
                        val tab = vm.getTab(id)
                        if (tab?.selected?.isNotEmpty() == true) vm.toggleSelect(id, item.path)
                        else if (item.directory) vm.navigate(id, item.path) else preview = item
                    }
                    val onContext: (Int, FileItem) -> Unit = { id, item -> vm.selectTab(id); context = id to item }
                    if (vm.dual && left != null && right != null) {
                        if (paneWidth >= 690.dp) {
                            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                key(left.id) { BrowserPane(vm, left, Modifier.weight(1f).fillMaxHeight(), onItem, onContext) }
                                key(right.id) { BrowserPane(vm, right, Modifier.weight(1f).fillMaxHeight(), onItem, onContext) }
                            }
                        } else {
                            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                key(left.id) { BrowserPane(vm, left, Modifier.weight(1f).fillMaxWidth(), onItem, onContext) }
                                key(right.id) { BrowserPane(vm, right, Modifier.weight(1f).fillMaxWidth(), onItem, onContext) }
                            }
                        }
                    } else if (left != null) {
                        key(left.id) { BrowserPane(vm, left, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), onItem, onContext) }
                    } else Spacer(Modifier.weight(1f))

                    vm.status?.let { status ->
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().padding(8.dp), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(status.label, fontWeight = FontWeight.SemiBold)
                                        Text("${status.complete}/${status.total}  ·  ${formatBytes(status.bytes)}", style = MaterialTheme.typography.labelMedium)
                                    }
                                    if(status.cancellable) TextButton(onClick = vm::cancelTask) { Text("Cancelar") }
                                }
                                if (status.current.isNotEmpty()) Text(status.current, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                            }
                        }
                    }
                    val selected = vm.active.selected.size
                    if (selected > 0) {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { vm.clearSelection() }) { Icon(Icons.Outlined.Close, "Limpiar selección") }
                                    Text("$selected seleccionados", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    TextButton(onClick = { vm.selectAll() }) { Text("Todos") }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    ActionChip("Copiar", Icons.Outlined.ContentCopy, vm.status == null) { vm.copyToClipboard(false) }
                                    ActionChip("Cortar", Icons.Outlined.ContentCut, vm.status == null) { vm.copyToClipboard(true) }
                                    ActionChip("Renombrar", Icons.Outlined.Edit, vm.status == null) { rename(vm.selectedFiles()) }
                                    ActionChip("ZIP", Icons.Outlined.Archive, vm.status == null) { archive(vm.selectedFiles()) }
                                    if (vm.dual) {
                                        ActionChip("Copiar al otro", Icons.Outlined.FileCopy, vm.status == null) { vm.transferOther(false) }
                                        ActionChip("Mover al otro", Icons.Outlined.DriveFileMove, vm.status == null) { vm.transferOther(true) }
                                    }
                                    if (selected == 1) ActionChip("Compartir", Icons.Outlined.Share, vm.status == null) { vm.selectedFiles().firstOrNull()?.let(share) }
                                    ActionChip("Eliminar", Icons.Outlined.Delete, vm.status == null) { deleteFiles = vm.selectedFiles() }
                                }
                            }
                        }
                    } else {
                        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!wide) IconButton(onClick = { showPlaces = true }) { Icon(Icons.Outlined.FolderOpen, "Ubicaciones") }
                                IconButton(onClick = { vm.toggleFavorite(vm.active.path) }) {
                                    Icon(if (vm.active.path in vm.favorites) Icons.Outlined.Star else Icons.Outlined.StarBorder, "Favorito", tint = MaterialTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.weight(1f))
                                vm.clipboard?.let { clip ->
                                    IconButton(onClick = vm::clearClipboard) { Icon(Icons.Outlined.Close, "Vaciar portapapeles") }
                                    FilledTonalButton(onClick = { vm.paste() }, enabled = vm.status == null) {
                                        Icon(Icons.Outlined.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pegar ${clip.paths.size}")
                                    }
                                }
                                Box {
                                    Button(onClick = { createMenu = true }, enabled = vm.status == null) {
                                        Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Nuevo")
                                    }
                                    DropdownMenu(expanded = createMenu, onDismissRequest = { createMenu = false }) {
                                        DropdownMenuItem(text = { Text("Carpeta") }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) }, onClick = { createMenu = false; newItem(true) })
                                        DropdownMenuItem(text = { Text("Archivo vacío") }, leadingIcon = { Icon(Icons.Outlined.NoteAdd, null) }, onClick = { createMenu = false; newItem(false) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showPlaces) ModalBottomSheet(onDismissRequest = { showPlaces = false }) {
        PlacesPanel(vm, requestPermission) { path -> vm.navigate(vm.focused, path); showPlaces = false }
    }
    if (trashOpen) AlertDialog(onDismissRequest = { trashOpen = false }, title = { Text("Papelera · ${vm.trashItems.size}") }, text = {
        if (vm.trashItems.isEmpty()) Text("No hay elementos en la papelera.")
        else Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            vm.trashItems.forEach { (stored, original) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(File(original).name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(original, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { vm.restoreTrashItem(stored) }) { Text("Restaurar") }
                }
            }
        }
    }, confirmButton = { if (vm.trashItems.isNotEmpty()) TextButton(onClick = { emptyTrashConfirm = true }) { Text("Vaciar") } }, dismissButton = { TextButton(onClick = { trashOpen = false }) { Text("Cerrar") } })
    if (emptyTrashConfirm) AlertDialog(onDismissRequest = { emptyTrashConfirm = false }, title = { Text("Vaciar papelera") }, text = { Text("Se eliminarán permanentemente ${vm.trashItems.size} elementos.") }, confirmButton = { TextButton(onClick = { emptyTrashConfirm = false; trashOpen = false; vm.emptyTrash() }) { Text("Eliminar permanentemente") } }, dismissButton = { TextButton(onClick = { emptyTrashConfirm = false }) { Text("Cancelar") } })
    if (duplicatesOpen) AlertDialog(onDismissRequest = { duplicatesOpen = false }, title = { Text("Duplicados") }, text = {
        when {
            vm.scanningDuplicates -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp)); Spacer(Modifier.width(12.dp)); Text("Analizando contenido…") }
            vm.duplicateGroups.isEmpty() -> Text("No se encontraron archivos duplicados en esta ubicación.")
            else -> Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text("${vm.duplicateGroups.size} grupos · compara las rutas antes de eliminar archivos.", style = MaterialTheme.typography.bodySmall)
                vm.duplicateGroups.forEachIndexed { i, group ->
                    Text("Grupo ${i + 1} · ${group.size} copias", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                    group.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 3.dp)) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { duplicatesOpen = false }) { Text("Cerrar") } })
    if (settings) AlertDialog(onDismissRequest = { settings = false }, title = { Text("Configuración") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Apariencia", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Sistema", "Claro", "Oscuro").forEach { mode -> FilterChip(selected = vm.darkMode == mode, onClick = { vm.setTheme(mode) }, label = { Text(mode) }) }
            }
            Text("Color de acento", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf("Verde", "Azul", "Violeta", "Rojo", "Ámbar", "Pizarra").forEachIndexed { index, label -> FilterChip(selected = vm.accent == index, onClick = { vm.chooseAccent(index) }, label = { Text(label) }) } }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Archivos ocultos", Modifier.weight(1f)); Switch(checked = vm.hidden, onCheckedChange = { vm.toggleHidden() })
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Tamaños de carpetas", Modifier.weight(1f)); Switch(checked = vm.folderSizes, onCheckedChange = { vm.toggleFolderSizes() }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Filas compactas", Modifier.weight(1f)); Switch(checked = vm.compact, onCheckedChange = { vm.toggleCompact() }) }
            Text("Nexo Files 0.1.0 · Sin conexión\nNo incluye anuncios ni telemetría.", style = MaterialTheme.typography.bodySmall)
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
        AlertDialog(onDismissRequest = { deleteFiles = null }, title = { Text("¿Eliminar permanentemente?") }, text = {
            Text("Se enviarán ${files.size} elemento(s) a la papelera. Podrás restaurarlos mientras no vacíes la papelera.")
        }, confirmButton = { Button(onClick = { deleteFiles = null; vm.delete(files) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { deleteFiles = null }) { Text("Cancelar") } })
    }
    context?.let { (id, item) ->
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
                    MenuAction("Calcular tamaño", Icons.Outlined.Info) { context = null; vm.measureFolder(item.file) }
                } else {
                    MenuAction("Vista rápida", Icons.Outlined.Visibility) { context = null; preview = item }
                    MenuAction("Abrir con", Icons.Outlined.OpenInNew) { context = null; open(item.file) }
                    MenuAction("Compartir", Icons.Outlined.Share) { context = null; share(item.file) }
                    if(item.ext in listOf("zip", "tar", "gz", "7z", "rar")) MenuAction("Extraer archivo", Icons.Outlined.Unarchive) { context = null; vm.extract(item.file) }
                }
                MenuAction("Copiar", Icons.Outlined.ContentCopy) { context = null; selectOnly(id, item); vm.copyToClipboard(false) }
                MenuAction("Cortar", Icons.Outlined.ContentCut) { context = null; selectOnly(id, item); vm.copyToClipboard(true) }
                MenuAction("Cambiar nombre", Icons.Outlined.Edit) { context = null; rename(listOf(item.file)) }
                MenuAction("Comprimir ZIP", Icons.Outlined.Archive) { context = null; archive(listOf(item.file)) }
                MenuAction("Propiedades", Icons.Outlined.Info) { context = null; info = item }
                MenuAction("Eliminar", Icons.Outlined.Delete, error = true) { context = null; deleteFiles = listOf(item.file) }
            }
        }
    }
    preview?.let { item ->
        PreviewDialog(item, { preview = null }, { open(item.file) }, { share(item.file) }, { preview = null; vm.extract(item.file) })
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

@Composable
private fun ActionChip(label: String, icon: ImageVector, enabled: Boolean, action: () -> Unit) {
    AssistChip(onClick = action, enabled = enabled, label = { Text(label) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })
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
private fun PlacesPanel(vm: BrowserViewModel, requestPermission: () -> Unit, navigate: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("Ubicaciones", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        vm.places.forEachIndexed { index, place ->
            NavigationItem(place.label, if(index == 0 && vm.permitted) Icons.Outlined.Storage else Icons.Outlined.Folder, vm.active.path == place.path) { navigate(place.path) }
        }
        if (vm.permitted) {
            val primary = vm.places.first().path
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text("Acceso rápido", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(Triple("Descargas", "Download", Icons.Outlined.Download), Triple("Documentos", "Documents", Icons.Outlined.Description),
                Triple("Imágenes", "Pictures", Icons.Outlined.Image), Triple("Cámara", "DCIM", Icons.Outlined.CameraAlt),
                Triple("Música", "Music", Icons.Outlined.MusicNote), Triple("Videos", "Movies", Icons.Outlined.Movie)).forEach { (label, folder, icon) ->
                val path = "$primary/$folder"
                NavigationItem(label, icon, vm.active.path == path) { navigate(path) }
            }
        } else TextButton(onClick = requestPermission) { Text("Permitir acceso al dispositivo") }
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Text("Favoritos", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if(vm.favorites.isEmpty()) Text("Usa la estrella para guardar una carpeta.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        vm.favorites.sorted().forEach { path ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { NavigationItem(vm.title(path), Icons.Outlined.StarBorder, vm.active.path == path) { navigate(path) } }
                IconButton(onClick = { vm.toggleFavorite(path) }) { Icon(Icons.Outlined.Close, "Quitar favorito", Modifier.size(18.dp)) }
            }
        }
        vm.capacity?.let { (total, free) ->
            if (total > 0) {
                Spacer(Modifier.height(14.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Unidad actual", fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(progress = { ((total - free).toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text("${formatBytes(free)} libres de ${formatBytes(total)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun NavigationItem(label: String, icon: ImageVector, active: Boolean, action: () -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, modifier = Modifier.fillMaxWidth().clickable(onClick = action)) {
        Row(Modifier.padding(vertical = 11.dp, horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun BrowserPane(vm: BrowserViewModel, tab: BrowserTab, modifier: Modifier, onItem: (Int, FileItem) -> Unit, onContext: (Int, FileItem) -> Unit) {
    val active = tab.id == vm.focused
    var sortMenu by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    Surface(modifier = modifier, shape = RoundedCornerShape(17.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if(active && vm.dual) 2.dp else 1.dp, if(active && vm.dual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (vm.dual) {
                    Surface(color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp), modifier = Modifier.clickable { vm.selectTab(tab.id) }) {
                        Text(if (tab.id == vm.leftId) "A" else "B", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, color = if(active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { vm.selectTab(tab.id); vm.back(tab.id) }, enabled = tab.back.isNotEmpty() || tab.query.isNotEmpty() || tab.selected.isNotEmpty()) { Icon(Icons.Outlined.ArrowBack, "Atrás") }
                IconButton(onClick = { vm.selectTab(tab.id); vm.up(tab.id) }, enabled = vm.rootFor(tab.path) != tab.path) { Icon(Icons.Outlined.ArrowUpward, "Subir carpeta") }
                Text(vm.title(tab.path), Modifier.weight(1f).clickable { vm.selectTab(tab.id) }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { vm.selectTab(tab.id); searchVisible = !searchVisible; if(!searchVisible) vm.search(tab.id, "", false) }) { Icon(Icons.Outlined.Search, "Buscar") }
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
            Breadcrumbs(vm, tab)
            if (searchVisible || tab.query.isNotEmpty()) {
                OutlinedTextField(value = tab.query, onValueChange = { vm.selectTab(tab.id); vm.search(tab.id, it, tab.recursive) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Buscar archivos por nombre") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = { IconButton(onClick = { vm.search(tab.id, "", false) }) { Icon(Icons.Outlined.Close, "Borrar búsqueda") } })
                FilterChip(selected = tab.recursive, onClick = { vm.search(tab.id, tab.query, !tab.recursive) }, label = { Text("Incluir subcarpetas") })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if(tab.loading) "Cargando…" else "${tab.entries.size} elementos", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(vm.sort.label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            if(tab.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            tab.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp)) }
            if(tab.truncated) Text("Límite de exploración alcanzado; acota la búsqueda.", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
            if (tab.entries.isEmpty() && !tab.loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if(tab.query.isNotBlank()) Icons.Outlined.Search else Icons.Outlined.FolderOpen, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.outline)
                        Text(if(tab.error != null) "Ubicación no disponible" else if(tab.query.isNotBlank()) "Sin coincidencias" else "Carpeta vacía", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if(vm.grid) {
                LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 105.dp), modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tab.entries, key = { it.path }) { item ->
                        GridFile(item, item.path in tab.selected, { onItem(tab.id, item) }, { vm.toggleSelect(tab.id, item.path) }, { onContext(tab.id, item) })
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(tab.entries, key = { it.path }) { item ->
                        FileRow(item, item.path in tab.selected, tab.recursive, { onItem(tab.id, item) }, { vm.toggleSelect(tab.id, item.path) }, { onContext(tab.id, item) }, vm.compact)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Breadcrumbs(vm: BrowserViewModel, tab: BrowserTab) {
    val root = vm.rootFor(tab.path) ?: tab.path
    val components = tab.path.removePrefix(root).trim('/').split('/').filter { it.isNotEmpty() }
    val scroll = rememberScrollState()
    LaunchedEffect(tab.path) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant).horizontalScroll(scroll).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(vm.title(root), style = MaterialTheme.typography.labelMedium, modifier = Modifier.clickable { vm.selectTab(tab.id); vm.navigate(tab.id, root) })
        var path = root
        components.forEach {
            path += "/$it"
            val target = path
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.outline)
            Text(it, modifier = Modifier.clickable { vm.selectTab(tab.id); vm.navigate(tab.id, target) }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun FileGlyph(item: FileItem, size: Int) {
    val (icon, color) = when {
        item.directory -> Icons.Outlined.Folder to MaterialTheme.colorScheme.primary
        item.ext in listOf("png", "jpg", "jpeg", "gif", "webp", "bmp") -> Icons.Outlined.Image to Color(0xFF5688AC)
        item.ext in listOf("mp4", "mkv", "webm", "mov", "avi") -> Icons.Outlined.Movie to Color(0xFF9176B7)
        item.ext in listOf("mp3", "wav", "ogg", "m4a", "flac") -> Icons.Outlined.MusicNote to Color(0xFFB87B47)
        item.ext == "pdf" -> Icons.Outlined.PictureAsPdf to Color(0xFFC46962)
        item.ext in listOf("zip", "rar", "7z", "tar", "gz") -> Icons.Outlined.Archive to MaterialTheme.colorScheme.tertiary
        else -> Icons.Outlined.InsertDriveFile to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = color.copy(alpha = .12f), shape = RoundedCornerShape(12.dp), modifier = Modifier.size(size.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size((size * .62f).dp), tint = color) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(item: FileItem, selected: Boolean, showPath: Boolean, tap: () -> Unit, select: () -> Unit, more: () -> Unit, compact: Boolean = false) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if(selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .combinedClickable(onClick = tap, onLongClick = select).padding(start = 6.dp, top = if (compact) 1.dp else 6.dp, bottom = if (compact) 1.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selected) Icon(Icons.Outlined.CheckCircle, "Seleccionado", Modifier.size(42.dp).padding(8.dp), tint = MaterialTheme.colorScheme.primary)
        else FileGlyph(item, 42)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(if (showPath) File(item.path).parent.orEmpty() else if(item.directory) "Carpeta" else "${formatBytes(item.length)} · ${item.ext.uppercase().ifBlank { "Archivo" }}",
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = more, modifier = Modifier.size(44.dp)) { Icon(Icons.Outlined.MoreVert, "Opciones de ${item.name}", Modifier.size(20.dp)) }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridFile(item: FileItem, selected: Boolean, tap: () -> Unit, select: () -> Unit, more: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = if(selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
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

@Composable
private fun ThumbnailOrGlyph(item: FileItem) {
    val isPicture = !item.directory && item.ext in listOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
    val picture by produceState<Bitmap?>(null, item.path, item.modified) {
        value = null
        if (isPicture) value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(item.path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 180) sample *= 2
                BitmapFactory.decodeFile(item.path, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
    }
    val bitmap = picture
    if(bitmap != null) Image(bitmap.asImageBitmap(), item.name, Modifier.size(52.dp, 40.dp).clip(RoundedCornerShape(7.dp)), contentScale = ContentScale.Crop)
    else FileGlyph(item, 40)
}
