package com.nexofiles.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.nexofiles.app.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Opens the real activity on the JVM, inside Nexo's private space, and uses every tool once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1600dp")
class ScreensTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(rule.activity)[BrowserViewModel::class.java]
    private val root get() = File(vm.places.last().path)

    private fun waitFor(what: String, condition: () -> Boolean) = rule.waitFor(what, condition)
    private fun file(name: String, text: String) = File(root, name).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun seen(text: String) = waitFor("texto $text") { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun startsAtHomeAndOpensCategories() {
        rule.onNodeWithText("Tu espacio").assertExists()
        file("informe.pdf", "x"); file("foto.png", "x")
        rule.onNodeWithText("PDF, texto y oficina").performScrollTo().performClick()
        waitFor("categoría cargada") { vm.active.entries.map { it.name } == listOf("informe.pdf") }
        rule.waitForIdle() // the back handler is enabled when the browser is drawn
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertTrue(vm.home)
    }

    @Test fun reopenedFolderShowsWhatChangedOutside() {
        file("d/uno.txt", "1")
        rule.runOnUiThread { vm.navigate(vm.focused, "${root.path}/d") }
        waitFor("primera lectura") { !vm.active.loading && vm.active.entries.size == 1 }
        file("d/dos.txt", "2"); file("d/.oculto", "3")
        rule.runOnUiThread { vm.navigate(vm.focused, root.path); vm.navigate(vm.focused, "${root.path}/d") }
        waitFor("segunda lectura") { !vm.active.loading && vm.active.entries.size == 2 }
        rule.runOnUiThread { vm.toggleHidden() }
        waitFor("ocultos") { !vm.active.loading && vm.active.entries.size == 3 }
    }

    @Test fun analyzerTrashesOnlyTheSelection() {
        file("a/copia1.bin", "igual"); file("b/copia2.bin", "igual"); File(root, "c/vacía").mkdirs()
        rule.runOnUiThread { vm.analyze(root.path) }
        waitFor("informe") { vm.analysis?.report != null }
        seen("Duplicados · 1")
        rule.onNodeWithText("Duplicados · 1").performClick()
        rule.onNodeWithText("Dejar la más antigua").performClick()
        rule.onNodeWithText("Enviar a papelera").performClick()
        rule.onAllNodesWithText("Enviar a papelera").onLast().performClick()
        waitFor("papelera") { vm.trashItems.size == 1 && vm.status == null }
        assertEquals(1, listOf("a/copia1.bin", "b/copia2.bin").count { File(root, it).exists() })
        waitFor("informe actualizado") { vm.analysis?.report?.duplicates?.isEmpty() == true }
        rule.runOnUiThread { vm.restore(vm.trashItems.single()) }
        waitFor("restaurado") { vm.trashItems.isEmpty() && vm.status == null }
        assertTrue(File(root, "a/copia1.bin").exists() && File(root, "b/copia2.bin").exists())
    }

    @Test fun editorSavesAndDetectsConflict() {
        val note = file("nota.txt", "uno")
        rule.runOnUiThread { vm.edit(note) }
        waitFor("editor") { vm.editor != null }
        rule.onNode(hasSetTextAction()).performTextReplacement("dos")
        rule.onNodeWithText("Guardar").performClick()
        rule.onAllNodesWithText("Guardar").onLast().performClick()
        waitFor("guardado") { note.readText() == "dos" && !vm.editorDirty }
        note.writeText("externo")
        rule.runOnUiThread { vm.editorText = "tres"; vm.saveEditor() }
        waitFor("conflicto") { vm.editor?.conflict == true }
        seen("El archivo cambió fuera de Nexo")
        assertEquals("externo", note.readText())
    }

    @Test fun comparesPanelsAndCopiesMissing() {
        file("x/solo.txt", "1"); File(root, "y").mkdirs()
        rule.runOnUiThread { vm.toggleDual(); vm.navigate(vm.leftId, "${root.path}/x"); vm.navigate(vm.rightId, "${root.path}/y"); vm.compare(false) }
        waitFor("comparación") { vm.comparison?.entries?.size == 1 }
        rule.onNodeWithText("Copiar 1 a B").performClick()
        waitFor("copiado") { File(root, "y/solo.txt").exists() && vm.status == null }
        seen("Las dos carpetas coinciden.")
    }

    @Test fun cleanupPurgesTrashAfterConfirmation() {
        val old = file("viejo.txt", "x")
        rule.runOnUiThread { vm.delete(listOf(old)) }
        waitFor("en papelera") { vm.trashItems.size == 1 && vm.status == null }
        rule.runOnUiThread { vm.loadCleanup() }
        seen("Nada se borra sin que lo elijas")
        rule.onNodeWithText("viejo.txt").performClick()
        rule.onNodeWithText("Borrar").performClick()
        rule.onAllNodesWithText("Borrar").onLast().performClick()
        waitFor("borrado") { vm.trashItems.isEmpty() && vm.status == null }
        assertFalse(root.listFiles()!!.any { it.name.startsWith(FileEngine.TRASH_PREFIX) })
    }

    @Test fun asksForPasswordAndExtracts() {
        val zip = File(root, "secreto.zip")
        val options = net.lingala.zip4j.model.ZipParameters().apply { isEncryptFiles = true; encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES }
        net.lingala.zip4j.ZipFile(zip, "clave".toCharArray()).use { it.addFile(file("dentro.txt", "hola"), options) }
        rule.runOnUiThread { vm.extract(zip) }
        waitFor("contraseña") { vm.passwordRequest != null }
        rule.onNode(hasSetTextAction()).performTextInput("clave")
        rule.onNodeWithText("Extraer").performClick()
        waitFor("extraído") { File(root, "secreto/dentro.txt").exists() && vm.status == null }
    }

    @Test fun copiesMovesAndLeavesNoJournal() {
        file("origen/a.txt", "a"); File(root, "destino").mkdirs()
        rule.runOnUiThread { vm.navigate(vm.focused, "${root.path}/origen") }
        waitFor("lista") { vm.active.entries.size == 1 }
        rule.runOnUiThread { vm.selectAll(); vm.copyToClipboard(true); vm.navigate(vm.focused, "${root.path}/destino"); vm.paste() }
        waitFor("movido") { File(root, "destino/a.txt").exists() && vm.status == null }
        assertNull(vm.clipboard)
        assertFalse(File(rule.activity.filesDir, "operation.json").exists())
    }

    @Test fun opensAudioLibraryVideoAndMetrics() {
        file("tema.mp3", "no es audio")
        val clip = file("clip.mp4", "no es video")
        rule.onNodeWithText("Audio").performScrollTo().performClick()
        seen("tema")
        rule.onNodeWithContentDescription("Volver").performClick()
        rule.runOnUiThread { vm.playVideo(FileItem(clip.path, clip.name, false, clip.length(), clip.lastModified())) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Girar pantalla").assertExists()
        rule.runOnUiThread { vm.closeVideo() }
        rule.onNodeWithContentDescription("Más opciones").performClick()
        rule.onAllNodesWithText("Configuración").onLast().performClick()
        rule.onNodeWithText("Ver mediciones de rendimiento").performClick()
        seen("Tiempos desde que abriste la app")
    }
}
