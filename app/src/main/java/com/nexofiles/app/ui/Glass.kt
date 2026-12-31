package com.nexofiles.app.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nexofiles.app.core.BackdropMode
import com.nexofiles.app.core.Metrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val LocalBackdrop = compositionLocalOf<ImageBitmap?> { null }

val ColorScheme.isDark: Boolean get() = onSurface.luminance() > .5f
/** Fill of a pane, card or field that lets the picture through. */
val ColorScheme.glass: Color get() = if (isDark) Color.Black.copy(alpha = .22f) else Color.White.copy(alpha = .42f)
/** Thin line that separates panes. */
val ColorScheme.hairline: Color get() = if (isDark) Color.White.copy(alpha = .13f) else Color.Black.copy(alpha = .12f)
/** Selected row or current place. */
val ColorScheme.highlight: Color get() = primary.copy(alpha = if (isDark) .26f else .18f)

/**
 * Draws a blurred picture behind the whole app.
 *
 * The picture is blurred, toned and bent at the window edges once, in the background, into a small bitmap.
 * After that each frame only draws an image, so scrolling costs the same as on a plain background, and it
 * looks the same on every supported Android version.
 */
@Composable
fun GlassBackground(mode: BackdropMode, stamp: Int, permitted: Boolean, picture: File, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val dark = MaterialTheme.colorScheme.isDark
    var size by remember { mutableStateOf(IntSize.Zero) }
    val image by produceState<ImageBitmap?>(null, mode, stamp, permitted, dark, size) {
        if (size.width == 0 || size.height == 0) return@produceState
        value = if (mode == BackdropMode.NONE) null else withContext(Dispatchers.Default) {
            Metrics.measure<Bitmap>("Preparar fondo") {
                val source = runCatching { if (mode == BackdropMode.WALLPAPER) wallpaper(context) else if (mode == BackdropMode.PICTURE) decode(picture) else null }.getOrNull()
                Backdrop.render(source, size.width, size.height, dark)
            }.asImageBitmap()
        }
    }
    CompositionLocalProvider(LocalBackdrop provides image, LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize().onSizeChanged { size = it }.glassBackdrop()) { content() }
    }
}

/** Paints the part of the picture that lies behind this element. Also for screens that cover the browser. */
@Composable
fun Modifier.glassBackdrop(): Modifier {
    val base = MaterialTheme.colorScheme.background
    val image = LocalBackdrop.current ?: return background(base)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var window by remember { mutableStateOf(IntSize.Zero) }
    return onGloballyPositioned { origin = it.positionInRoot(); window = it.findRootCoordinates().size }.drawBehind {
        clipRect { translate(-origin.x, -origin.y) { drawImage(image, dstSize = window) } }
    }
}

@Composable
fun GlassCard(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, modifier, shape = RoundedCornerShape(14.dp), color = colors.glass, contentColor = colors.onSurface, border = BorderStroke(1.dp, colors.hairline), content = content)
}

/** The system wallpaper. Android only gives it to apps with access to all files; otherwise this fails or returns the factory one. */
private fun wallpaper(context: Context): Bitmap? {
    if (!android.os.Environment.isExternalStorageManager()) return null
    val manager = WallpaperManager.getInstance(context)
    if (manager.wallpaperInfo != null) return null // a live wallpaper has no picture
    @Suppress("MissingPermission")
    val bitmap = (manager.drawable as? BitmapDrawable)?.bitmap
    manager.forgetLoadedWallpaper()
    return bitmap
}

private fun decode(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= Backdrop.LONG_SIDE) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

object Backdrop {
    /** Enough for something this blurred; the screen stretches it smoothly. */
    const val LONG_SIDE = 480

    fun render(source: Bitmap?, width: Int, height: Int, dark: Boolean): Bitmap {
        val scale = LONG_SIDE / max(width, height).toFloat()
        val w = (width * scale).roundToInt().coerceAtLeast(8)
        val h = (height * scale).roundToInt().coerceAtLeast(8)
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        if (source == null) sunset(canvas, w.toFloat(), h.toFloat())
        else {
            val readable = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
            canvas.drawColor(android.graphics.Color.BLACK)
            canvas.drawBitmap(readable, crop(readable.width, readable.height, w, h), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        var pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val radius = if (source == null) 9 else 3 // the drawn shapes have hard edges
        repeat(3) { pixels = blurRows(blurRows(pixels, w, h, radius), h, w, radius) } // each pass also swaps rows and columns
        tone(pixels, dark)
        small.setPixels(bend(pixels, w, h), 0, w, 0, 0, w, h)
        return small
    }

    /** Largest centred part of the source with the proportions of the window. */
    internal fun crop(sw: Int, sh: Int, w: Int, h: Int): Rect {
        val scale = min(sw / w.toFloat(), sh / h.toFloat())
        val cw = (w * scale).roundToInt().coerceIn(1, sw)
        val ch = (h * scale).roundToInt().coerceIn(1, sh)
        return Rect((sw - cw) / 2, (sh - ch) / 2, (sw + cw) / 2, (sh + ch) / 2)
    }

    /** Averages each row over 2 * radius + 1 pixels and returns the result transposed. */
    private fun blurRows(from: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val to = IntArray(from.size)
        val count = 2 * radius + 1
        for (y in 0 until h) {
            val row = y * w
            var r = 0; var g = 0; var b = 0
            for (i in -radius..radius) { val p = from[row + i.coerceIn(0, w - 1)]; r += p shr 16 and 255; g += p shr 8 and 255; b += p and 255 }
            for (x in 0 until w) {
                to[x * h + y] = 255 shl 24 or (r / count shl 16) or (g / count shl 8) or (b / count)
                val a = from[row + min(x + radius + 1, w - 1)]; val z = from[row + max(x - radius, 0)]
                r += (a shr 16 and 255) - (z shr 16 and 255); g += (a shr 8 and 255) - (z shr 8 and 255); b += (a and 255) - (z and 255)
            }
        }
        return to
    }

    /** Keeps the hue, but limits how bright (dark theme) or how dark (light theme) it gets, so that any picture leaves the text readable. */
    private fun tone(pixels: IntArray, dark: Boolean) {
        for (i in pixels.indices) {
            val p = pixels[i]
            var r = (p shr 16 and 255) / 255f; var g = (p shr 8 and 255) / 255f; var b = (p and 255) / 255f
            if (dark) {
                val luminance = .2126f * r.pow(GAMMA) + .7152f * g.pow(GAMMA) + .0722f * b.pow(GAMMA)
                val k = min(.72f, (DARK_LIMIT / max(luminance, .001f)).pow(1 / GAMMA))
                r *= k; g *= k; b *= k
            } else {
                val light = .2126f * r + .7152f * g + .0722f * b
                val k = min(.40f, (1 - LIGHT_LIMIT) / max(1 - light, .001f))
                r = 1 - (1 - r) * k; g = 1 - (1 - g) * k; b = 1 - (1 - b) * k
            }
            pixels[i] = 255 shl 24 or ((r * 255).roundToInt() shl 16) or ((g * 255).roundToInt() shl 8) or (b * 255).roundToInt()
        }
    }
    internal const val DARK_LIMIT = .088f
    private const val GAMMA = 2.2f
    internal const val LIGHT_LIMIT = .80f

    /** Near the window edges reads the picture from further inside, like the thick rim of a pane of glass. */
    private fun bend(from: IntArray, w: Int, h: Int): IntArray {
        val band = min(w, h) * .055f
        val pull = band * 2.6f
        fun push(distance: Float): Float { val t = 1 - (distance / band).coerceIn(0f, 1f); return pull * (1 - sqrt(1 - t * t)) }
        val columns = IntArray(w) { x -> (x + push(x.toFloat()) - push((w - 1 - x).toFloat())).roundToInt().coerceIn(0, w - 1) }
        val rows = IntArray(h) { y -> (y + push(y.toFloat()) - push((h - 1 - y).toFloat())).roundToInt().coerceIn(0, h - 1) }
        return IntArray(from.size) { from[rows[it / w] * w + columns[it % w]] }
    }

    /** Nexo's own picture, for when there is no other: dusk over the sea. */
    private fun sunset(canvas: Canvas, w: Float, h: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val horizon = h * .68f
        paint.shader = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(0xFF14205E.toInt(), 0xFF1F49B8.toInt(), 0xFF8A4FC4.toInt(), 0xFFF0719E.toInt()), floatArrayOf(0f, .38f, .70f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, horizon, paint)
        paint.shader = LinearGradient(0f, horizon, 0f, h, intArrayOf(0xFF2C86B8.toInt(), 0xFF1B3A8E.toInt(), 0xFF120F3C.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, horizon, w, h, paint)
        paint.shader = null
        val unit = min(w, h)
        fun cloud(x: Float, size: Float, color: Int) {
            paint.color = color
            floatArrayOf(-.9f, .30f, .30f, -.35f, .62f, .42f, .15f, .95f, .46f, .62f, .60f, .40f, 1.1f, .26f, .28f).toList().chunked(3).forEach { (dx, dy, r) ->
                canvas.drawCircle(w * x + dx * size * unit, horizon - dy * size * unit, r * size * unit, paint)
            }
        }
        cloud(.60f, .34f, 0xFF3FA7B5.toInt()); cloud(.66f, .30f, 0xFFF58BA0.toInt())
        cloud(.90f, .22f, 0xFF4B8FC0.toInt()); cloud(.16f, .15f, 0xFFB565C8.toInt())
        paint.color = 0xFF0E1440.toInt()
        canvas.drawCircle(w * .98f, h * .02f, unit * .24f, paint); canvas.drawCircle(w * .80f, -h * .02f, unit * .15f, paint)
        paint.color = 0xFF2A1460.toInt()
        canvas.drawCircle(w * .22f, h * 1.02f, unit * .20f, paint)
    }
}
