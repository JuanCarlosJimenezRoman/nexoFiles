package com.nexofiles.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nexofiles.app.core.FileEngine
import com.nexofiles.app.core.FileItem
import com.nexofiles.app.core.formatBytes
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.math.max

private sealed interface Preview {
    data object Loading : Preview
    data class Picture(val image: Bitmap, val caption: String = "") : Preview
    data class Text(val value: String, val truncated: Boolean) : Preview
    data class Zip(val entries: List<String>) : Preview
    data class Info(val message: String) : Preview
}

private suspend fun loadPreview(file: File): Preview = withContext(Dispatchers.IO) {
    try {
        when (file.extension.lowercase(Locale.ROOT)) {
            "jpg", "jpeg", "png", "webp", "bmp", "gif" -> {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var scale = 1
                while (max(bounds.outWidth, bounds.outHeight) / scale > 1800) scale *= 2
                val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = scale })
                if (bitmap == null) Preview.Info("No se pudo decodificar la imagen") else Preview.Picture(bitmap, "${bounds.outWidth} × ${bounds.outHeight} px")
            }
            "pdf" -> {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        if (renderer.pageCount == 0) return@withContext Preview.Info("PDF vacío")
                        renderer.openPage(0).use { page ->
                            val factor = minOf(1f, 1400f / max(page.width, page.height))
                            val bitmap = Bitmap.createBitmap(max(1, (page.width * factor).toInt()), max(1, (page.height * factor).toInt()), Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            Preview.Picture(bitmap, "Página 1 de ${renderer.pageCount}")
                        }
                    }
                }
            }
            "zip" -> Preview.Zip(FileEngine.zipEntries(file, FileEngine.NONE))
            "tar" -> Preview.Zip(FileEngine.tarEntries(file, FileEngine.NONE))
            "7z" -> Preview.Zip(FileEngine.sevenZEntries(file, FileEngine.NONE))
            "rar" -> Preview.Zip(FileEngine.rarEntries(file, FileEngine.NONE))
            "txt", "md", "csv", "json", "xml", "html", "css", "js", "ts", "tsx", "kt", "java", "rs", "py", "sql", "log", "yaml", "yml", "ini", "sh", "gradle", "toml" -> {
                val limit = 64 * 1024
                val buffer = ByteArray(limit + 1)
                val read = file.inputStream().use { input ->
                    var n = 0
                    while (n < buffer.size) { val got = input.read(buffer, n, buffer.size - n); if (got < 0) break; n += got }
                    n
                }
                Preview.Text(String(buffer, 0, minOf(read, limit), Charsets.UTF_8), read > limit)
            }
            else -> Preview.Info("Usa Abrir con para reproducir o visualizar este formato.")
        }
    } catch (c: CancellationException) { throw c }
    catch (e: Exception) { Preview.Info(e.message ?: "Vista previa no disponible") }
}

@Composable
fun PreviewDialog(item: FileItem, onDismiss: () -> Unit, onOpen: () -> Unit, onShare: () -> Unit, onExtract: () -> Unit) {
    var preview by remember(item.path) { mutableStateOf<Preview>(Preview.Loading) }
    var zipFolder by remember(item.path) { mutableStateOf("") }
    LaunchedEffect(item.path) { preview = loadPreview(item.file) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth(.94f).fillMaxHeight(.85f).widthIn(max = 840.dp)) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${item.ext.uppercase().ifBlank { "ARCHIVO" }}  ·  ${formatBytes(item.length)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Cerrar") }
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (val content = preview) {
                        Preview.Loading -> CircularProgressIndicator()
                        is Preview.Picture -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(content.image.asImageBitmap(), item.name, Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit)
                            Text(content.caption, style = MaterialTheme.typography.labelMedium)
                        }
                        is Preview.Text -> Column(Modifier.fillMaxSize()) {
                            if (content.truncated) Text("Vista limitada a 64 KB", color = MaterialTheme.colorScheme.tertiary)
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxSize()) {
                                Text(content.value, modifier = Modifier.padding(12.dp).verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        is Preview.Zip -> {
                            val children = remember(content, zipFolder) {
                                content.entries.asSequence().filter { it.startsWith(zipFolder) && it != zipFolder }.map {
                                    val tail = it.removePrefix(zipFolder)
                                    tail.substringBefore('/') + if ('/' in tail) "/" else ""
                                }.distinct().sortedWith(compareByDescending<String> { it.endsWith("/") }.thenBy { it.lowercase() }).toList()
                            }
                            Column(Modifier.fillMaxSize()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(enabled = zipFolder.isNotEmpty(), onClick = { zipFolder = zipFolder.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } }) { Icon(Icons.Outlined.ArrowBack, "Subir en ZIP") }
                                    Text("/$zipFolder", modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text("${children.size} elementos", style = MaterialTheme.typography.labelMedium)
                                LazyColumn {
                                    items(children, key = { it }) { name ->
                                        val folder = name.endsWith("/")
                                        Row(Modifier.fillMaxWidth().clickable(enabled = folder) { zipFolder += name }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(if (folder) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile, null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(12.dp))
                                            Text(name.trimEnd('/'), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (folder) Icon(Icons.Outlined.ChevronRight, null)
                                        }
                                    }
                                }
                            }
                        }
                        is Preview.Info -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.InsertDriveFile, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text(content.message)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item.ext in listOf("zip", "tar", "gz", "7z", "rar")) FilledTonalButton(onClick = onExtract, modifier = Modifier.weight(1f)) { Text("Extraer") }
                    else Button(onClick = onOpen, modifier = Modifier.weight(1f)) { Text("Abrir con") }
                    OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) { Text("Compartir") }
                }
            }
        }
    }
}
