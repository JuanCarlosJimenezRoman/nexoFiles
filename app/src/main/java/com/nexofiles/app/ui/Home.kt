package com.nexofiles.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexofiles.app.core.*

private class HomeCard(val label: String, val detail: String, val icon: ImageVector, val action: () -> Unit)

@Composable
fun HomeScreen(vm: BrowserViewModel, modifier: Modifier, requestPermission: () -> Unit, onTrash: () -> Unit, onLibrary: () -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = when { maxWidth >= 840.dp -> 4; maxWidth >= 560.dp -> 3; else -> 2 }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Tu espacio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            if (!vm.permitted) GlassCard(onClick = requestPermission) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("Acceso al dispositivo", fontWeight = FontWeight.SemiBold)
                        Text("Sin él solo verás los archivos del espacio privado de Nexo.", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Permitir", color = MaterialTheme.colorScheme.primary)
                }
            }
            GlassCard(onClick = { vm.navigate(vm.focused, vm.places.first().path) }) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(vm.title(vm.rootFor(vm.active.path)?.takeUnless(NetworkPlaces::isRemote) ?: vm.places.first().path), fontWeight = FontWeight.SemiBold)
                    val capacity = vm.capacity
                    if (capacity == null) Text("Calculando espacio…")
                    else {
                        val (total, free) = capacity
                        LinearProgressIndicator(progress = { if (total <= 0) 0f else ((total - free).toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text("${formatBytes(total - free)} usados · ${formatBytes(free)} libres de ${formatBytes(total)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Section("Explorar", columns, listOf(
                HomeCard("Imágenes", "Fotos y capturas", Icons.Outlined.Image) { vm.openCategory(Category.IMAGES) },
                HomeCard("Videos", "Con reproductor", Icons.Outlined.Movie) { vm.openCategory(Category.VIDEOS) },
                HomeCard("Audio", "Biblioteca y colas", Icons.Outlined.LibraryMusic, onLibrary),
                HomeCard("Documentos", "PDF, texto y oficina", Icons.Outlined.Description) { vm.openCategory(Category.DOCUMENTS) },
                HomeCard("Recientes", "Últimos 30 días", Icons.Outlined.Schedule) { vm.openCategory(Category.RECENT) }
            ))
            Section("Herramientas", columns, listOf(
                HomeCard("Analizador", "Grandes, vacías y duplicados", Icons.Outlined.PieChart) { vm.analyze() },
                HomeCard("Limpieza", "Revisar antes de borrar", Icons.Outlined.CleaningServices, vm::loadCleanup),
                HomeCard("Papelera", if (vm.trashItems.isEmpty()) "Vacía" else "${vm.trashItems.size} elementos", Icons.Outlined.Delete, onTrash)
            ))
        }
    }
}

@Composable
private fun Section(title: String, columns: Int, cards: List<HomeCard>) {
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    cards.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { card ->
                GlassCard(onClick = card.action, modifier = Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(card.icon, null, tint = MaterialTheme.colorScheme.primary)
                        Text(card.label, fontWeight = FontWeight.Medium)
                        Text(card.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
