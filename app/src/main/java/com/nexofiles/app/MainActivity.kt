package com.nexofiles.app

import android.content.ClipData
import android.content.Intent
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.nexofiles.app.core.BrowserViewModel
import com.nexofiles.app.core.FileEngine
import com.nexofiles.app.ui.NexoApp
import com.nexofiles.app.ui.NexoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var vm: BrowserViewModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm = ViewModelProvider(this)[BrowserViewModel::class.java]
        setContent {
            NexoTheme(vm.darkMode, accent = vm.accent) {
                NexoApp(vm, ::requestAccess, { openOrShare(it, false) }, { openOrShare(it, true) })
            }
        }
    }
    override fun onResume() {
        super.onResume()
        if (::vm.isInitialized) vm.refreshPermission()
    }
    private fun requestAccess() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            catch (_: ActivityNotFoundException) { vm.tell("Abre Ajustes > Acceso especial > Acceso a todos los archivos") }
        }
    }
    private fun openOrShare(file: File, share: Boolean) {
        lifecycleScope.launch {
            try {
                if (!file.isFile) { vm.tell("Solo se pueden abrir o compartir archivos"); return@launch }
                val uri = withContext(Dispatchers.IO) {
                    try {
                        FileProvider.getUriForFile(this@MainActivity, "$packageName.files", file)
                    } catch (_: IllegalArgumentException) {
                        // Portable volumes may not be inside FileProvider's primary external root.
                        // Export only the explicitly selected file into a narrowly scoped cache.
                        require(file.length() <= 150L * 1024 * 1024) { "Para abrir un archivo grande de una SD, cópialo primero al almacenamiento interno" }
                        val dir = File(cacheDir, "exports").apply { mkdirs() }
                        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
                        val copied = FileEngine.copy(file, dir, FileEngine.NONE)
                        copied.setLastModified(System.currentTimeMillis())
                        FileProvider.getUriForFile(this@MainActivity, "$packageName.files", copied)
                    }
                }
                val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
                val intent = if (share) Intent(Intent.ACTION_SEND).apply {
                    this.type = type; putExtra(Intent.EXTRA_STREAM, uri)
                } else Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, type) }
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                intent.clipData = ClipData.newRawUri(file.name, uri)
                startActivity(Intent.createChooser(intent, if (share) "Compartir archivo" else "Abrir con"))
            } catch (e: Exception) { vm.tell(e.message ?: "No se pudo abrir el archivo") }
        }
    }
}
