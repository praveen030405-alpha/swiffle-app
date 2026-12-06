package com.swiffle.app.ui.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The corner editor operates on normalized TL, TR, BR, BL coordinates in the upright image. */
internal object ScanPerspective {
    val fullFrame = listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f))

    fun valid(corners: List<Offset>): Boolean {
        if (corners.size != 4 || corners.any {
                !it.x.isFinite() || !it.y.isFinite() || it.x !in 0f..1f || it.y !in 0f..1f
            }
        ) return false
        var twiceArea = 0f
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            val c = corners[(i + 2) % 4]
            val ab = b - a
            val bc = c - b
            if (ab.getDistance() < 0.045f || ab.x * bc.y - ab.y * bc.x <= 0.003f) return false
            twiceArea += a.x * b.y - a.y * b.x
        }
        return twiceArea >= 0.03f
    }

    suspend fun preview(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        decode(context, uri, 1400, 1_960_000)
    }

    suspend fun suggestCorners(bitmap: Bitmap): List<Offset>? = withContext(Dispatchers.Default) {
        val (w, h) = boundedSize(bitmap.width, bitmap.height, 220, 48_400)
        val sample = Bitmap.createScaledBitmap(bitmap, w, h, true)
        try {
            val pixels = IntArray(w * h)
            sample.getPixels(pixels, 0, w, 0, 0, w, h)
            detectDocument(pixels, w, h)
        } finally {
            if (sample !== bitmap) sample.recycle()
        }
    }

    /**
     * Recheck the actual still, not the older preview frame. When the still's edge
     * evidence is weak (e.g. mild motion), keep a recent valid shutter observation.
     */
    suspend fun captureCorners(photo: Bitmap, shutter: List<Offset>?): List<Offset>? =
        withContext(Dispatchers.Default) {
            val (w, h) = boundedSize(photo.width, photo.height, 480, 230_400)
            val sample = Bitmap.createScaledBitmap(photo, w, h, true)
            val detected = try {
                val pixels = IntArray(w * h)
                sample.getPixels(pixels, 0, w, 0, 0, w, h)
                val luma = ByteArray(pixels.size) { i ->
                    val rgb = pixels[i]
                    ((77 * Color.red(rgb) + 150 * Color.green(rgb) + 29 * Color.blue(rgb)) shr 8).toByte()
                }
                analyzeFrameForDocument(java.nio.ByteBuffer.wrap(luma), w, h, w, 1, 0)
            } finally {
                if (sample !== photo) sample.recycle()
            }
            val tracked = shutter?.takeIf(::valid)
            val still = detected.takeIf { it.isDetected }?.points()?.takeIf(::valid)
            when {
                still != null && (tracked == null || detected.edgeSharpness >= .60f) -> still
                tracked != null -> tracked
                else -> suggestCorners(photo)?.takeIf(::valid)
            }
        }

    suspend fun previewEdits(source: Bitmap, corners: List<Offset>, filter: ScanFilter, size: ScanSize): Bitmap =
        withContext(Dispatchers.Default) {
            val cancel = { coroutineContext.ensureActive() }
            render(source, corners, filter, size, preview = true, checkCancellation = cancel)
        }

    suspend fun export(
        context: Context,
        uri: Uri,
        corners: List<Offset>,
        filter: ScanFilter = ScanFilter.ORIGINAL,
        size: ScanSize = ScanSize.DETAIL,
    ): Uri = withContext(Dispatchers.IO) {
        require(valid(corners)) { "Move the corners into a four-sided page shape." }
        if (corners == fullFrame && filter == ScanFilter.ORIGINAL && size == ScanSize.DETAIL) return@withContext uri
        val source = decode(context, uri, ScanSize.DETAIL.maxEdge, ScanSize.DETAIL.maxPixels)
        try {
            val cancel = { coroutineContext.ensureActive() }
            val corrected = render(source, corners, filter, size, preview = false, checkCancellation = cancel)
            try {
                cancel()
                writeJpeg(context, corrected)
            } finally {
                corrected.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    private fun render(
        source: Bitmap,
        corners: List<Offset>,
        filter: ScanFilter,
        size: ScanSize,
        preview: Boolean,
        checkCancellation: () -> Unit,
    ): Bitmap {
        require(valid(corners)) { "Move the corners into a four-sided page shape." }
        val pixels = corners.map { Offset(it.x * source.width, it.y * source.height) }
        val (nativeWidth, nativeHeight) = outputSize(pixels)
        val (width, height) = boundedSize(nativeWidth, nativeHeight,
            if (preview) minOf(900, size.maxEdge) else size.maxEdge,
            if (preview) minOf(810_000, size.maxPixels) else size.maxPixels)
        val sourcePoints = FloatArray(8) { index ->
            if (index % 2 == 0) pixels[index / 2].x else pixels[index / 2].y
        }
        val w = width.toFloat()
        val h = height.toFloat()
        val projective = Matrix()
        if (!projective.setPolyToPoly(sourcePoints, 0, floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, 4)) {
            throw IOException("The selected corners could not be straightened.")
        }
        val corrected = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            corrected.eraseColor(Color.WHITE)
            val selected = Path().apply {
                moveTo(pixels[0].x, pixels[0].y)
                for (i in 1..3) lineTo(pixels[i].x, pixels[i].y)
                close()
            }
            Canvas(corrected).apply {
                concat(projective)
                // Don't draw source regions outside the quad across a projective horizon.
                clipPath(selected)
                drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            }
            applyScanFilter(corrected, filter, checkCancellation)
            checkCancellation()
            return corrected
        } catch (e: Exception) {
            corrected.recycle()
            throw e
        }
    }

    private fun writeJpeg(context: Context, bitmap: Bitmap): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File.createTempFile("scan_corrected_", ".jpg", dir)
        try {
            file.outputStream().use {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it)) throw IOException("Could not write this scan.")
            }
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    internal fun outputSize(points: List<Offset>): Pair<Int, Int> {
        val width = maxOf((points[1] - points[0]).getDistance(), (points[2] - points[3]).getDistance())
        val height = maxOf((points[3] - points[0]).getDistance(), (points[2] - points[1]).getDistance())
        return boundedSize(ceil(width).toInt(), ceil(height).toInt(), 3200, 8_000_000)
    }

    internal fun boundedSize(width: Int, height: Int, maxEdge: Int, maxPixels: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val scale = min(1.0, min(maxEdge.toDouble() / maxOf(width, height), sqrt(maxPixels.toDouble() / (width.toDouble() * height))))
        return floor(width * scale).toInt().coerceAtLeast(1) to floor(height * scale).toInt().coerceAtLeast(1)
    }

    private fun decode(context: Context, uri: Uri, maxEdge: Int, maxPixels: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) return decodeModern(context, uri, maxEdge, maxPixels)
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Could not open this image.")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight).toLong() > maxEdge.toLong() * sample ||
            bounds.outWidth.toLong() * bounds.outHeight > maxPixels.toLong() * sample * sample) {
            sample *= 2
        }
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: IOException) { ExifInterface.ORIENTATION_NORMAL }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: throw IOException("Could not open this image.")
        val transform = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { transform.setRotate(90f); transform.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { transform.setRotate(-90f); transform.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(-90f)
        }
        if (transform.isIdentity) return decoded
        return try {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
        } finally {
            decoded.recycle()
        }
    }

    @RequiresApi(28)
    private fun decodeModern(context: Context, uri: Uri, maxEdge: Int, maxPixels: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val (w, h) = boundedSize(info.size.width, info.size.height, maxEdge, maxPixels)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (w != info.size.width || h != info.size.height) decoder.setTargetSize(w, h)
        }

    /**
     * A conservative photo-level suggestion: a single large neutral paper region must fit a
     * convex quadrilateral, stay fully in frame, and show contrast across every edge. This is
     * not the live camera heuristic and never modifies the source without user confirmation.
     */
    internal fun detectDocument(pixels: IntArray, width: Int, height: Int): List<Offset>? {
        if (width < 28 || height < 28 || pixels.size != width * height) return null
        val size = pixels.size
        val brightness = IntArray(size)
        val histogram = IntArray(256)
        pixels.forEachIndexed { i, value ->
            val r = value shr 16 and 255
            val g = value shr 8 and 255
            val b = value and 255
            val luma = (54 * r + 183 * g + 19 * b) shr 8
            brightness[i] = luma
            histogram[luma]++
        }
        fun percentile(q: Double): Int {
            var counted = 0
            for (i in histogram.indices) {
                counted += histogram[i]
                if (counted > q * size) return i
            }
            return 255
        }
        val dark = percentile(.15)
        val light = percentile(.82)
        if (light < 173 || light - dark < 48) return null
        val threshold = ((dark + light) / 2).coerceIn(150, 225)
        val filled = BooleanArray(size) { i ->
            val value = pixels[i]
            val r = value shr 16 and 255
            val g = value shr 8 and 255
            val b = value and 255
            brightness[i] >= threshold && maxOf(r, g, b) - minOf(r, g, b) <= 55
        }
        val queue = IntArray(size)
        var bestSize = 0
        var bestCorners: IntArray? = null
        for (first in filled.indices) {
            if (!filled[first]) continue
            val corners = intArrayOf(first, first, first, first)
            val scores = intArrayOf(Int.MAX_VALUE, Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE)
            var head = 0
            var tail = 1
            var nearBorder = false
            filled[first] = false
            queue[0] = first
            fun enqueue(index: Int) {
                if (!filled[index]) return
                filled[index] = false
                queue[tail++] = index
            }
            while (head < tail) {
                val i = queue[head++]
                val x = i % width
                val y = i / width
                val margin = min(width, height) / 24
                if (x <= margin || x >= width - margin - 1 || y <= margin || y >= height - margin - 1) nearBorder = true
                // Use aspect-normalized signs for corner extrema.
                val sum = x * height + y * width
                val difference = x * height - y * width
                if (sum < scores[0]) { scores[0] = sum; corners[0] = i }
                if (difference > scores[1]) { scores[1] = difference; corners[1] = i }
                if (sum > scores[2]) { scores[2] = sum; corners[2] = i }
                if (difference < scores[3]) { scores[3] = difference; corners[3] = i }
                if (x > 0) enqueue(i - 1)
                if (x < width - 1) enqueue(i + 1)
                if (y > 0) enqueue(i - width)
                if (y < height - 1) enqueue(i + width)
            }
            if (!nearBorder && tail > bestSize) {
                bestSize = tail
                bestCorners = corners
            }
        }
        if (bestSize < size * .22 || bestSize > size * .90) return null
        val corners = bestCorners?.map { Offset((it % width + .5f) / width, (it / width + .5f) / height) } ?: return null
        if (!valid(corners)) return null
        val points = corners.map { Offset(it.x * width, it.y * height) }
        var cross = 0f
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % 4]
            cross += a.x * b.y - b.x * a.y
        }
        val density = bestSize / (cross * .5f)
        if (density !in .80f..1.18f) return null

        fun sample(at: Offset): Int {
            val x = at.x.roundToInt().coerceIn(0, width - 1)
            val y = at.y.roundToInt().coerceIn(0, height - 1)
            return brightness[y * width + x]
        }
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % 4]
            val v = b - a
            val length = hypot(v.x, v.y)
            val normal = Offset(-v.y / length, v.x / length)
            val step = (min(width, height) * .023f).coerceIn(2.5f, 4.5f)
            var contrasts = 0
            for (n in 2..14) {
                val at = a + v * (n / 16f)
                if (sample(at + normal * step) - sample(at - normal * step) >= 30) contrasts++
            }
            if (contrasts < 9) return null
        }
        return corners
    }
}
