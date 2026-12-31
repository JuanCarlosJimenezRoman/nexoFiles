package com.nexofiles.app.ui

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexofiles.app.BuildConfig
import com.nexofiles.app.core.*
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Full-screen tool drawn over the browser; the snackbar stays visible above it. */
@Composable
fun ToolScreen(title: String, subtitle: String, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize().glassBackdrop(), color = MaterialTheme.colorScheme.glass, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.ArrowBack, "Volver") }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                actions()
            }
            content()
        }
    }
}

@Composable
fun OperationPanel(vm: BrowserViewModel) {
    val status = vm.status
    val interrupted = vm.interrupted
    if (status == null && interrupted == null) return
    Surface(color = MaterialTheme.colorScheme.glass, contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.hairline), modifier = Modifier.fillMaxWidth().padding(8.dp), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(12.dp)) {
            if (status != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (vm.paused) "${status.label} · en pausa" else status.label, fontWeight = FontWeight.SemiBold)
                        Text("${status.complete}/${status.total}  ·  ${formatBytes(status.bytes)}", style = MaterialTheme.typography.labelMedium)
                    }
                    if (status.cancellable) {
                        TextButton(onClick = vm::togglePause) { Text(if (vm.paused) "Reanudar" else "Pausar") }
                        TextButton(onClick = vm::cancelTask) { Text("Cancelar") }
                    }
                }
                if (status.current.isNotEmpty()) Text(status.current, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                if (status.total > 1 || vm.paused) LinearProgressIndicator(progress = { if (status.total == 0) 0f else status.complete.toFloat() / status.total }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            } else if (interrupted != null) {
                Text(if (interrupted.move) "Movimiento interrumpido" else "Copia interrumpida", fontWeight = FontWeight.SemiBold)
                Text("Quedan ${interrupted.pending.size} elementos hacia ${interrupted.destination}", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = vm::discardInterrupted) { Text("Descartar") }
                    TextButton(onClick = vm::resumeInterrupted) { Text("Continuar") }
                }
            }
        }
    }
}

private enum class Findings(val label: String) { LARGE("Grandes"), DUPLICATES("Duplicados"), EMPTY("Carpetas vacías"), LEFTOVERS("Candidatos"), RECENT("Recientes"), FOLDERS("Por carpeta") }

@Composable
fun AnalysisScreen(vm: BrowserViewModel, analysis: Analysis) {
    var tab by remember { mutableStateOf(Findings.LARGE) }
    var selected by remember(analysis.folder) { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }
    val report = analysis.report
    fun shortFolder(path: String) = path.removePrefix(analysis.folder).trimStart('/').ifEmpty { "En esta carpeta" }
    ToolScreen("Analizador", analysis.folder, vm::cancelAnalysis, actions = {
        if (!analysis.running) IconButton(onClick = { selected = emptySet(); vm.analyze(analysis.folder) }) { Icon(Icons.Outlined.Refresh, "Analizar de nuevo") }
    }) {
        if (analysis.running) Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("${analysis.files} archivos revisados")
            Text(analysis.current, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = vm::cancelAnalysis) { Text("Cancelar") }
        }
        analysis.error?.let { Text(it, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
        if (report != null) {
            // Paths leave the report once trashed; drop them from the selection too.
            val sizes = remember(report) {
                (report.largest + report.recent + report.leftovers + report.emptyFolders + report.duplicates.flatten()).associate { it.path() to it.size() }
            }
            LaunchedEffect(sizes) { selected = selected.filterTo(HashSet()) { it in sizes } }
            Text(buildString {
                append("${report.files} archivos · ${formatBytes(report.bytes)}")
                if (report.unreadable > 0) append(" · ${report.unreadable} sin permiso de lectura")
                if (report.truncated) append(" · límite de elementos alcanzado, resultado parcial")
            }, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Findings.entries.forEach { f ->
                    val count = when (f) { Findings.LARGE -> report.largest.size; Findings.DUPLICATES -> report.duplicates.size; Findings.EMPTY -> report.emptyFolders.size; Findings.LEFTOVERS -> report.leftovers.size; Findings.RECENT -> report.recent.size; Findings.FOLDERS -> report.folders.size }
                    FilterChip(selected = tab == f, onClick = { tab = f }, label = { Text("${f.label} · $count") })
                }
            }
            val groups: List<Pair<String, List<StorageAnalyzer.Item>>> = remember(report, tab) {
                when (tab) {
                    Findings.LARGE -> byFolder(report.largest)
                    Findings.RECENT -> byFolder(report.recent)
                    Findings.LEFTOVERS -> byFolder(report.leftovers)
                    Findings.EMPTY -> byFolder(report.emptyFolders)
                    Findings.DUPLICATES -> report.duplicates.map { "${it.size} copias de ${formatBytes(it.first().size())}" to it }
                    Findings.FOLDERS -> emptyList()
                }
            }
            val toggle: (StorageAnalyzer.Item, List<StorageAnalyzer.Item>) -> Unit = { item, group ->
                val next = if (item.path() in selected) selected - item.path() else selected + item.path()
                if (tab == Findings.DUPLICATES && group.all { it.path() in next }) vm.tell("Conserva al menos una copia de cada grupo") else selected = next
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                if (tab == Findings.FOLDERS) items(report.folders, key = { it.path() }) { folder ->
                    Column(Modifier.fillMaxWidth().clickable { vm.cancelAnalysis(); vm.navigate(vm.focused, folder.path()) }.padding(vertical = 8.dp)) {
                        Row { Text(File(folder.path()).name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text(formatBytes(folder.size())) }
                        LinearProgressIndicator(progress = { if (report.bytes == 0L) 0f else folder.size().toFloat() / report.bytes }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        Text("${folder.files()} archivos", style = MaterialTheme.typography.bodySmall)
                    }
                }
                else if (groups.isEmpty()) item { Text("Nada que mostrar aquí.", Modifier.padding(16.dp)) }
                groups.forEachIndexed { index, (title, items) ->
                    item(key = "g$index") {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (tab == Findings.DUPLICATES) title else shortFolder(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // The first copy is the oldest one, usually the original.
                            if (tab == Findings.DUPLICATES) TextButton(onClick = { selected = selected - items.first().path() + items.drop(1).map { it.path() } }) { Text("Dejar la más antigua") }
                        }
                    }
                    items(items, key = { "$index|${it.path()}" }) { item -> FindingRow(item, item.path() in selected, if (tab == Findings.DUPLICATES) shortFolder(File(item.path()).parent.orEmpty()) else null, { toggle(item, items) }) { vm.cancelAnalysis(); vm.navigate(vm.focused, File(item.path()).parent.orEmpty()) } }
                }
            }
            if (selected.isNotEmpty()) SelectionBar("${selected.size} seleccionados · ${formatBytes(selected.sumOf { sizes[it] ?: 0L })}", "Enviar a papelera", vm.status == null) { confirm = true }
        }
        OperationPanel(vm)
    }
    if (confirm) ConfirmDialog("¿Enviar a la papelera?", "Se moverán ${selected.size} elementos. Podrás restaurarlos hasta que vacíes la papelera; el espacio se libera al vaciarla.", "Enviar a papelera", { confirm = false }) {
        confirm = false; vm.deleteAnalyzed(selected)
    }
}
private fun byFolder(items: List<StorageAnalyzer.Item>) = items.groupBy { File(it.path()).parent.orEmpty() }.toList()

@Composable
private fun FindingRow(item: StorageAnalyzer.Item, checked: Boolean, folder: String?, toggle: () -> Unit, reveal: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = { toggle() })
        Column(Modifier.weight(1f)) {
            Text(File(item.path()).name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(folder ?: "${formatBytes(item.size())} · ${DateFormat.getDateInstance().format(Date(item.modified()))}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = reveal) { Icon(Icons.Outlined.FolderOpen, "Abrir su carpeta") }
    }
}

@Composable
private fun SelectionBar(text: String, action: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.glass, contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f)); Button(onClick = onClick, enabled = enabled) { Text(action) }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { Button(onClick = onConfirm) { Text(action) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
fun CleanupScreen(vm: BrowserViewModel, cleanup: Cleanup, openSettings: (String) -> Unit) {
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmCache by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    val items = vm.trashItems.filter { it.stored in cleanup.trashBytes }
    val chosen = items.filter { it.stored in selected }
    val chosenBytes = chosen.sumOf { cleanup.trashBytes[it.stored] ?: 0L }
    ToolScreen("Limpieza", "Nada se borra sin que lo elijas y confirmes", vm::closeCleanup) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { CleanupCard("Caché de Nexo", "${formatBytes(cleanup.cacheBytes)} en copias temporales para compartir", "Vaciar", cleanup.cacheBytes > 0 && vm.status == null) { confirmCache = true } }
            item { CleanupCard("Archivos por revisar", "Temporales, registros, instaladores, duplicados y carpetas vacías", "Analizar", true) { vm.closeCleanup(); vm.analyze() } }
            item { CleanupCard("Almacenamiento de Android", "La caché de otras apps solo se puede vaciar desde Ajustes", "Abrir", true) { openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) } }
            item { CleanupCard("Aplicaciones", "Desinstalar o vaciar la caché de una app", "Abrir", true) { openSettings(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS) } }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Papelera · ${formatBytes(cleanup.trashBytes.values.sum())}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (items.isNotEmpty()) TextButton(onClick = { selected = if (chosen.size == items.size) emptySet() else items.mapTo(HashSet()) { it.stored } }) { Text(if (chosen.size == items.size) "Ninguno" else "Todos") }
                }
            }
            if (items.isEmpty()) item { Text("La papelera está vacía.") }
            items(items, key = { it.stored }) { item ->
                val toggle = { selected = if (item.stored in selected) selected - item.stored else selected + item.stored }
                Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(item.stored in selected, onCheckedChange = { toggle() })
                    Column(Modifier.weight(1f)) {
                        Text(File(item.original).name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatBytes(cleanup.trashBytes[item.stored] ?: 0)} · ${File(item.original).parent.orEmpty()}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (chosen.isNotEmpty()) SelectionBar("${chosen.size} elementos · ${formatBytes(chosenBytes)}", "Borrar", vm.status == null) { confirmTrash = true }
        OperationPanel(vm)
    }
    if (confirmCache) ConfirmDialog("¿Vaciar la caché de Nexo?", "Se borrarán ${formatBytes(cleanup.cacheBytes)} de copias temporales. Tus archivos no cambian.", "Vaciar", { confirmCache = false }) { confirmCache = false; vm.clearCache() }
    if (confirmTrash) ConfirmDialog("¿Borrar permanentemente?", "Se borrarán ${chosen.size} elementos (${formatBytes(chosenBytes)}). No se pueden recuperar.", "Borrar", { confirmTrash = false }) { confirmTrash = false; selected = emptySet(); vm.purgeTrash(chosen, vm::loadCleanup) }
}
@Composable
private fun CleanupCard(title: String, text: String, action: String, enabled: Boolean, onClick: () -> Unit) {
    Card { Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(text, style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = onClick, enabled = enabled) { Text(action) }
    } }
}

@Composable
fun ComparisonScreen(vm: BrowserViewModel, comparison: Comparison) {
    var showSame by remember { mutableStateOf(false) }
    val counts = remember(comparison.entries) { comparison.entries.groupingBy { it.state() }.eachCount() }
    fun count(state: FolderCompare.State) = counts[state] ?: 0
    ToolScreen("Comparar paneles", "A: ${comparison.left}  ·  B: ${comparison.right}", vm::closeComparison) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = !comparison.content, onClick = { vm.compare(false) }, label = { Text("Tamaño y fecha") })
            FilterChip(selected = comparison.content, onClick = { vm.compare(true) }, label = { Text("Contenido (más lento)") })
            FilterChip(selected = showSame, onClick = { showSame = !showSame }, label = { Text("Ver iguales · ${count(FolderCompare.State.SAME)}") })
        }
        if (comparison.running) Column(Modifier.padding(16.dp)) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(comparison.current, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
        comparison.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        val shown = remember(comparison.entries, showSame) { comparison.entries.filter { showSame || it.state() != FolderCompare.State.SAME } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            if (!comparison.running && comparison.error == null && shown.isEmpty()) item { Text("Las dos carpetas coinciden.", Modifier.padding(vertical = 16.dp)) }
            items(shown, key = { it.relative() }) { entry ->
                Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Text(entry.relative() + if (entry.directory()) "/" else "", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(when (entry.state()) {
                        FolderCompare.State.ONLY_LEFT -> "Solo en A"
                        FolderCompare.State.ONLY_RIGHT -> "Solo en B"
                        FolderCompare.State.SAME -> "Igual"
                        else -> "Distinto · A ${formatBytes(entry.leftSize())} · B ${formatBytes(entry.rightSize())}"
                    }, style = MaterialTheme.typography.bodySmall, color = if (entry.state() == FolderCompare.State.DIFFERENT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        OperationPanel(vm)
        val ready = !comparison.running && vm.status == null
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { vm.copyMissing(true) }, enabled = ready && count(FolderCompare.State.ONLY_LEFT) > 0, modifier = Modifier.weight(1f)) { Text("Copiar ${count(FolderCompare.State.ONLY_LEFT)} a B") }
            FilledTonalButton(onClick = { vm.copyMissing(false) }, enabled = ready && count(FolderCompare.State.ONLY_RIGHT) > 0, modifier = Modifier.weight(1f)) { Text("Copiar ${count(FolderCompare.State.ONLY_RIGHT)} a A") }
        }
    }
}

@Composable
fun PasswordDialog(vm: BrowserViewModel, request: PasswordRequest) {
    var password by remember(request) { mutableStateOf("") }
    AlertDialog(onDismissRequest = vm::cancelPassword, title = { Text(request.file.name) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(request.message)
            OutlinedTextField(password, { password = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        }
    }, confirmButton = { Button(enabled = password.isNotEmpty(), onClick = { vm.extract(request.file, password) }) { Text("Extraer") } },
        dismissButton = { TextButton(onClick = vm::cancelPassword) { Text("Cancelar") } })
}

@Composable
fun MetricsDialog(onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val text = remember { Metrics.report(BuildConfig.VERSION_NAME) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Mediciones") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tiempos desde que abriste la app. No salen de tu dispositivo.", style = MaterialTheme.typography.bodySmall)
            SelectionContainer { Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("Copiar") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
}

@Composable
fun EditorScreen(vm: BrowserViewModel, editor: Editor) {
    var confirmSave by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val dirty = vm.editorDirty
    ToolScreen(editor.document.file.name + if (dirty) " •" else "", if (dirty) "Cambios sin guardar" else editor.document.file.parent.orEmpty(), { if (dirty) confirmLeave = true else vm.closeEditor() }, actions = {
        Button(onClick = { confirmSave = true }, enabled = dirty && !editor.saving) { Text(if (editor.saving) "Guardando…" else "Guardar") }
    }) {
        TextField(vm.editorText, { vm.editorText = it }, Modifier.fillMaxWidth().weight(1f).padding(8.dp), textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
    }
    if (confirmSave) ConfirmDialog("¿Guardar los cambios?", "Se reemplazará el contenido de ${editor.document.file.name}.", "Guardar", { confirmSave = false }) { confirmSave = false; vm.saveEditor() }
    if (confirmLeave) ConfirmDialog("¿Descartar los cambios?", "Hay cambios sin guardar en ${editor.document.file.name}.", "Descartar", { confirmLeave = false }) { confirmLeave = false; vm.closeEditor() }
    if (editor.conflict) ConfirmDialog("El archivo cambió fuera de Nexo", "Otra app lo modificó o lo borró desde que lo abriste. Si continúas, se perderá esa versión.", "Reemplazar", vm::dismissConflict) { vm.saveEditor(force = true) }
}
