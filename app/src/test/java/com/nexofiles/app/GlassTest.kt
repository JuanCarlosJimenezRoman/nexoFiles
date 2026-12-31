package com.nexofiles.app

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.nexofiles.app.core.*
import com.nexofiles.app.ui.Backdrop
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the real screens with Android's own renderer over the blurred background. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class GlassTest {
    init { System.setProperty("robolectric.pixelCopyRenderMode", "hardware") }
    @get:Rule(order = 0) val fresh = FreshApp()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(rule.activity)[BrowserViewModel::class.java]
    private val root get() = File(vm.places.last().path)

    private fun shot(name: String): Bitmap {
        // The background is prepared on another thread.
        repeat(6) { rule.waitForIdle(); Thread.sleep(60) }
        val window = rule.activity.window
        val bitmap = Bitmap.createBitmap(window.decorView.width, window.decorView.height, Bitmap.Config.ARGB_8888)
        var result = -1
        PixelCopy.request(window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
        rule.waitFor("captura") { result == PixelCopy.SUCCESS }
        System.getProperty("glass.shots")?.let { dir -> File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return bitmap
    }
    private fun openFolder() {
        listOf("Fotos", "Viaje", "Trabajo", "Recibos").forEach { File(root, "Proyecto/$it").mkdirs() }
        (1..30).forEach { File(root, "Proyecto/" + listOf("foto$it.jpg", "clase$it.mp4", "tema$it.mp3", "libro$it.pdf", "copia$it.zip")[it % 5]).writeText("x".repeat(it * 90)) }
        rule.runOnUiThread { vm.navigate(vm.focused, "${root.path}/Proyecto") }
        rule.waitFor("lista") { !vm.active.loading && vm.active.entries.size == 34 }
    }
    /** Colours down the right edge of the list, where rows have no text. */
    private fun colours(bitmap: Bitmap) = (bitmap.height / 4 until bitmap.height * 3 / 4 step 8).map { bitmap.getPixel(bitmap.width * 7 / 10, it) }.toSet().size

    @Test fun phone() {
        shot("tel-inicio")
        openFolder()
        assertTrue("el fondo se ve detrás de la lista", colours(shot("tel-lista")) > 15)
        rule.runOnUiThread { vm.toggleSelect(vm.focused, vm.active.entries[2].path) }
        shot("tel-seleccion")
        rule.runOnUiThread { vm.clearSelection(); vm.toggleGrid() }
        shot("tel-cuadricula")
        rule.runOnUiThread { vm.toggleGrid(); vm.toggleDual() }
        shot("tel-doble")
        rule.runOnUiThread { vm.toggleDual(); vm.setTheme("Claro") }
        shot("tel-claro")
        rule.runOnUiThread { vm.chooseBackdrop(BackdropMode.NONE) }
        assertTrue("liso", colours(shot("tel-liso")) < 6)
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-hdpi") fun tablet() {
        shot("tab-inicio")
        openFolder()
        shot("tab-lista")
        rule.runOnUiThread { vm.toggleSelect(vm.focused, vm.active.entries[1].path); vm.toggleSelect(vm.focused, vm.active.entries[5].path) }
        shot("tab-seleccion")
        rule.runOnUiThread { vm.clearSelection(); vm.toggleDual() }
        shot("tab-doble")
        rule.runOnUiThread { vm.toggleDual(); vm.analyze(root.path) }
        rule.waitFor("informe") { vm.analysis?.report != null }
        shot("tab-analizador")
        rule.runOnUiThread { vm.cancelAnalysis(); vm.setTheme("Claro") }
        shot("tab-claro")
    }

    @Test @Config(sdk = [30]) fun oldestAndroid() { openFolder(); assertTrue(colours(shot("android11")) > 15) }

    @Test fun anyPictureLeavesTextReadable() {
        fun contrast(a: Float, b: Float) = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
        for (fill in listOf(0xFFFFFFFF, 0xFF000000, 0xFFFFFF00, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF)) {
            val source = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(fill.toInt()) }
            for ((dark, text) in listOf(true to Color(0xFFD0CDDD), false to Color(0xFF494656))) {
                val picture = Backdrop.render(source, 1920, 1200, dark)
                assertEquals(480 to 300, picture.width to picture.height)
                val ratio = contrast(Color(picture.getPixel(240, 150)).luminance(), text.luminance())
                assertTrue("${fill.toString(16)} oscuro=$dark contraste $ratio", ratio >= 4.5f)
            }
        }
    }
}
