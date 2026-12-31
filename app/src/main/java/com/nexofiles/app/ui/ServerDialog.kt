package com.nexofiles.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nexofiles.app.core.*

/** Add a shared folder, or edit [server]. Saves only after connecting. */
@Composable
fun ServerDialog(vm: BrowserViewModel, server: Server?, onDismiss: () -> Unit) {
    var host by remember { mutableStateOf(server?.let { if (it.port == 445) it.host else "${it.host}:${it.port}" }.orEmpty()) }
    var share by remember { mutableStateOf(server?.share.orEmpty()) }
    var name by remember { mutableStateOf(server?.name.orEmpty()) }
    var user by remember { mutableStateOf(server?.user.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf(server?.domain.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    val address = host.trim().removePrefix("smb://").trim('/', '\\')
    val port = if (address.count { it == ':' } == 1) address.substringAfter(':').toIntOrNull()?.takeIf { it in 1..65535 } else 445
    val folder = share.trim().trim('/', '\\')
    val valid = address.isNotEmpty() && port != null && folder.isNotEmpty() && '/' !in folder && '\\' !in folder && '/' !in address
    val bare = if (address.count { it == ':' } == 1) address.substringBefore(':') else address
    // A saved password is only for the same account on the same server.
    val sameAccount = server != null && server.user == user.trim() && server.host == bare
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(if (server == null) "Añadir carpeta de red" else "Editar carpeta de red") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Carpeta compartida de un PC, NAS o router (SMB 2 o 3).", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(host, { host = it }, label = { Text("Servidor") }, placeholder = { Text("192.168.1.20") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(share, { share = it }, label = { Text("Carpeta compartida") }, singleLine = true)
            OutlinedTextField(user, { user = it }, label = { Text("Usuario (vacío: invitado)") }, singleLine = true)
            if (user.isNotBlank()) OutlinedTextField(password, { password = it }, label = { Text(if (sameAccount) "Contraseña (vacía: la guardada)" else "Contraseña") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (user.isNotBlank()) OutlinedTextField(domain, { domain = it }, label = { Text("Dominio (opcional)") }, singleLine = true)
            OutlinedTextField(name, { name = it }, label = { Text("Nombre para mostrar (opcional)") }, singleLine = true)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (server != null) TextButton(onClick = { confirmRemove = true }, enabled = !busy) { Text("Quitar de Nexo", color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        Button(enabled = valid && !busy, onClick = {
            busy = true; error = null
            val next = Server(server?.id ?: NetworkPlaces.newId(), name.trim().ifEmpty { "$folder en $bare" }, bare, port ?: 445, folder, domain.trim(), user.trim())
            vm.saveServer(next, if (sameAccount && password.isEmpty()) null else password) { failure -> busy = false; error = failure; if (failure == null) onDismiss() }
        }) { Text("Conectar") }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancelar") } })
    if (confirmRemove && server != null) ConfirmDialog("¿Quitar ${server.name}?", "Se olvidan el acceso y su contraseña. Los archivos del servidor no cambian.", "Quitar", { confirmRemove = false }) { vm.removeServer(server); onDismiss() }
}
