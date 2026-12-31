package com.nexofiles.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.nexofiles.app.core.BrowserViewModel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Starts the app as if Android had stopped it after the first of three copies. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp")
class RecoveryTest {
    private lateinit var source: File
    private lateinit var target: File
    private lateinit var stage: File
    @get:Rule(order = 0) val interrupted = object : FreshApp() {
        override fun before() {
            super.before()
            val files = ApplicationProvider.getApplicationContext<android.app.Application>().filesDir
            source = File(files, "workspace/origen").apply { mkdirs() }
            target = File(files, "workspace/destino").apply { mkdirs() }
            listOf("1", "2", "3").forEach { File(source, it).writeText(it) }
            File(target, "1").writeText("1")
            stage = File(target, ".nexo-stage-x").apply { mkdirs(); setLastModified(1_000) }
            File(files, "operation.json").writeText(JSONObject().put("pending", JSONArray(listOf("1", "2", "3").map { File(source, it).path })).put("destination", target.path).put("move", false).toString())
            File(files, "operation.done").writeText("1")
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun continuesWithWhatWasLeft() {
        val vm = ViewModelProvider(rule.activity)[BrowserViewModel::class.java]
        rule.waitFor("aviso") { rule.onAllNodesWithText("Copia interrumpida").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, vm.interrupted?.pending?.size)
        rule.onNodeWithText("Continuar").performClick()
        rule.waitFor("terminado") { vm.status == null && vm.interrupted == null && File(target, "3").exists() && !stage.exists() }
        assertEquals(setOf("1", "2", "3"), target.list()!!.toSet())
        assertFalse(File(rule.activity.filesDir, "operation.json").exists())
    }
}
