package dev.omalauncher.graphics

import java.io.InputStream
import android.os.Build
import android.media.ExifInterface
import android.graphics.Matrix
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.core.graphics.createBitmap
import com.caverock.androidsvg.RenderOptions
import com.caverock.androidsvg.SVG
import java.io.File
import kotlin.math.roundToInt

/** Running out of memory while decoding kills the process: [maxBytes] is checked before. */
fun decodeSampled(
    file: File,
    minWidth: Int,
    minHeight: Int = minWidth,
    maxBytes: Long = Long.MAX_VALUE,
): Bitmap? = decodeSampled(minWidth, minHeight, maxBytes) { options -> BitmapFactory.decodeFile(file.path, options) }

fun decodeSampled(
    bytes: ByteArray,
    minWidth: Int,
    minHeight: Int = minWidth,
    maxBytes: Long = Long.MAX_VALUE,
): Bitmap? = decodeSampled(minWidth, minHeight, maxBytes) { options -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }

private fun decodeSampled(
    minWidth: Int,
    minHeight: Int,
    maxBytes: Long,
    decode: (BitmapFactory.Options) -> Bitmap?,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    decode(bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= minWidth && bounds.outHeight / (sample * 2) >= minHeight) sample *= 2
    if (4L * ceilDiv(bounds.outWidth, sample) * ceilDiv(bounds.outHeight, sample) > maxBytes) return null
    return decode(BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun ceilDiv(
    a: Int,
    b: Int,
) = (a + b - 1) / b

fun decodeIcon(
    file: File,
    size: Int,
): Bitmap? {
    if (file.extension != "svg") return decodeSampled(file, size)
    return runCatching { renderSvg(file.inputStream().use { SVG.getFromInputStream(it) }, size, null) }.getOrNull()
}

fun decodeSvgIcon(
    svg: String,
    size: Int,
    color: Int,
): Bitmap? = runCatching { renderSvg(SVG.getFromString(svg), size, RenderOptions().css("svg { color: #%06x }".format(color and 0xffffff))) }.getOrNull()

fun decodeImageIcon(
    bytes: ByteArray,
    size: Int,
): Bitmap? {
    // A small PNG can hold a huge flat image.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
    val src = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull() ?: return null
    val scale = size.toFloat() / maxOf(src.width, src.height)
    val w = (src.width * scale).roundToInt().coerceAtLeast(1)
    val h = (src.height * scale).roundToInt().coerceAtLeast(1)
    return createBitmap(size, size).also { out ->
        Canvas(out).drawBitmap(src, null, Rect((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
    }
}

private fun renderSvg(
    svg: SVG,
    size: Int,
    options: RenderOptions?,
): Bitmap {
    if (svg.documentViewBox == null && svg.documentWidth > 0 && svg.documentHeight > 0) {
        svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
    }
    svg.setDocumentWidth("100%")
    svg.setDocumentHeight("100%")
    return createBitmap(size, size).also { svg.renderToCanvas(Canvas(it), options) }
}

private const val MAX_SCREEN_SIDE = 8192

internal fun screenScale(
    width: Int,
    height: Int,
    side: Int,
): Float = minOf(side.toFloat() / minOf(width, height), MAX_SCREEN_SIDE.toFloat() / maxOf(width, height))

/** A hardware bitmap needs no upload on the first frame. */
fun decodeForScreen(
    file: File,
    context: Context,
): Bitmap? {
    val screen = context.resources.displayMetrics
    val side = maxOf(screen.widthPixels, screen.heightPixels) * 3 / 4
    return runCatching {
        if (Build.VERSION.SDK_INT < 28) {
            return@runCatching decodeLegacy({ file.inputStream() }) { w, h ->
                val scale = screenScale(w, h, side)
                if (scale < 1f) (w * scale).roundToInt() to (h * scale).roundToInt() else null
            }
        }
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val (w, h) = info.size.width to info.size.height
            val scale = screenScale(w, h, side)
            if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt(), (h * scale).roundToInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
        }
    }.getOrNull()
}

class WallpaperPosition(
    val scale: Float,
    val x: Float,
    val y: Float,
)

fun placeWallpaper(
    bmpW: Int,
    bmpH: Int,
    w: Int,
    h: Int,
    offset: Float,
): WallpaperPosition {
    val scale = maxOf(w.toFloat() / bmpW, h.toFloat() / bmpH)
    val hidden = bmpW * scale - w
    val travel = minOf(hidden, w / 2f)
    return WallpaperPosition(
        scale,
        x = -((hidden - travel) / 2 + travel * offset.coerceIn(0f, 1f)),
        y = -(bmpH * scale - h) / 2,
    )
}

fun DrawScope.drawWallpaper(
    image: ImageBitmap,
    offset: Float,
) {
    val at = placeWallpaper(image.width, image.height, size.width.toInt(), size.height.toInt(), offset)
    withTransform({
        clipRect()
        translate(at.x, at.y)
        scale(at.scale, at.scale, Offset.Zero)
    }) {
        drawImage(image, filterQuality = FilterQuality.Medium)
    }
}

fun decodeLegacy(
    open: () -> InputStream?,
    target: (Int, Int) -> Pair<Int, Int>?,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val orientation =
        runCatching { open()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrNull()
    val (degrees, mirrored) =
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
            ExifInterface.ORIENTATION_TRANSPOSE -> 90f to true
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
            ExifInterface.ORIENTATION_TRANSVERSE -> 270f to true
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
            else -> 0f to false
        }
    val turned = degrees % 180f != 0f
    val width = if (turned) bounds.outHeight else bounds.outWidth
    val height = if (turned) bounds.outWidth else bounds.outHeight
    val (w, h) = target(width, height) ?: (width to height)
    var sample = 1
    while (width / (sample * 2) >= w && height / (sample * 2) >= h) sample *= 2
    val decoded = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val matrix = Matrix().apply { postRotate(degrees) }
    if (mirrored) matrix.postScale(-1f, 1f)
    val across = if (turned) decoded.height else decoded.width
    val down = if (turned) decoded.width else decoded.height
    matrix.postScale(w.toFloat() / across, h.toFloat() / down)
    if (matrix.isIdentity) return decoded
    return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also { if (it !== decoded) decoded.recycle() }
}
