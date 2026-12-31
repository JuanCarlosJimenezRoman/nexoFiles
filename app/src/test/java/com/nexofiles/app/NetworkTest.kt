package com.nexofiles.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.nexofiles.app.core.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Uses the app against a real server. tools/test-smb.sh screens starts one; otherwise this is skipped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1600dp")
class NetworkTest {
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(rule.activity)[BrowserViewModel::class.java]
    private val port = System.getenv("NEXO_SMB_PORT")
    @Before fun needsServer() = assumeTrue(port != null)

    private fun field(label: String, text: String) = rule.onNode(hasSetTextAction() and hasText(label)).performTextInput(text)
    private fun idle() = rule.waitFor("operación") { vm.status == null }
    private fun listed(names: Set<String>) = rule.waitFor("lista $names, hay ${vm.active.entries.map { it.name }} ${vm.active.error}") { !vm.active.loading && vm.active.entries.map { it.name }.toSet() == names }

    @Test fun addsServerAndWorksWithItsFiles() {
        val served = File(System.getenv("NEXO_SMB_DIR")!!)
        val local = File(vm.places.first { it.subtitle == "Privado" }.path)
        rule.onNodeWithText("Añadir carpeta de red").performScrollTo().performClick()
        field("Servidor", "127.0.0.1:$port"); field("Carpeta compartida", "datos"); field("Usuario (vacío: invitado)", "ana"); field("Contraseña", "mala")
        rule.onNodeWithText("Conectar").performClick()
        rule.waitFor("rechazo") { rule.onAllNodesWithText("El servidor rechazó el usuario o la contraseña").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(vm.servers.isEmpty())
        rule.onNode(hasSetTextAction() and hasText("Contraseña")).performTextReplacement("clave")
        rule.onNodeWithText("Conectar").performClick()
        rule.waitFor("guardado") { vm.servers.size == 1 }
        val root = vm.servers.single().path
        listed(emptySet())
        assertFalse(File(rule.activity.filesDir, "network.json").readText().contains("clave"))

        // Local to server, by the clipboard.
        File(local, "carpeta").mkdirs(); File(local, "carpeta/nota.txt").writeText("hola")
        rule.runOnUiThread { vm.navigate(vm.focused, local.path) }
        listed(setOf("carpeta"))
        rule.runOnUiThread { vm.selectAll(); vm.copyToClipboard(true); vm.navigate(vm.focused, root); vm.paste() }
        rule.waitFor("subido") { File(served, "carpeta/nota.txt").exists() && vm.status == null }
        assertFalse(File(local, "carpeta").exists())
        listed(setOf("carpeta"))

        // Open a remote file through a temporary copy that cannot be edited by mistake.
        rule.runOnUiThread { vm.navigate(vm.focused, "$root/carpeta") }
        listed(setOf("nota.txt"))
        rule.waitForIdle()
        rule.onNodeWithText("nota.txt").performClick()
        rule.waitFor("vista previa") { rule.onAllNodesWithText("Editar").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("hola", File(rule.activity.cacheDir, "exports").walk().single { it.name == "nota.txt" }.readText())
        rule.onNodeWithText("Editar").performClick(); rule.waitForIdle()
        assertNull(vm.editor)
        idle()

        rule.runOnUiThread { vm.rename(listOf(File("$root/carpeta/nota.txt")), "otra.txt") }
        listed(setOf("otra.txt"))
        rule.runOnUiThread { vm.create("nueva", true) }
        listed(setOf("otra.txt", "nueva"))

        // Back to the device, then delete on the server after its own warning.
        rule.runOnUiThread { vm.clearSelection(); vm.toggleSelect(vm.focused, "$root/carpeta/otra.txt"); vm.copyToClipboard(false); vm.navigate(vm.focused, local.path); vm.paste() }
        rule.waitFor("bajado") { File(local, "otra.txt").exists() && vm.status == null }
        rule.runOnUiThread { vm.navigate(vm.focused, root) }
        listed(setOf("carpeta"))
        rule.runOnUiThread { vm.selectAll() }
        rule.waitFor("aviso oculto") { vm.message == null } // It covers the selection bar.
        rule.onNodeWithContentDescription("Eliminar").performScrollTo().performClick()
        rule.onNodeWithText("¿Eliminar del servidor?").assertExists()
        rule.onAllNodesWithText("Eliminar").onLast().performClick()
        rule.waitFor("borrado") { !File(served, "carpeta").exists() && vm.status == null }
        assertTrue(vm.trashItems.isEmpty())

        rule.runOnUiThread { vm.removeServer(vm.servers.single()) }
        rule.waitFor("quitado") { vm.servers.isEmpty() && vm.active.path == vm.places.first().path }
    }
}
