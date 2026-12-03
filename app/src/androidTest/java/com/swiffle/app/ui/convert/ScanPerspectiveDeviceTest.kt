package com.swiffle.app.ui.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.ExifInterface
import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanPerspectiveDeviceTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun flattensOffAxisPageAtSourceResolutionAndKeepsOriginal() = runBlocking {
        val corners = listOf(Offset(.19f, .12f), Offset(.84f, .18f), Offset(.90f, .86f), Offset(.08f, .79f))
        val bitmap = Bitmap.createBitmap(2040, 1500, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GREEN)
        val page = Path().apply {
            moveTo(corners[0].x * bitmap.width, corners[0].y * bitmap.height)
            for (i in 1..3) lineTo(corners[i].x * bitmap.width, corners[i].y * bitmap.height)
            close()
        }
        Canvas(bitmap).apply {
            drawPath(page, Paint().apply { color = Color.WHITE })
            drawCircle(1020f, 750f, 100f, Paint().apply { color = Color.RED })
        }
        val source = write("warp", bitmap)
        bitmap.recycle()
        try {
            val input = uri(source)
            val untouched = source.readBytes()
            assertEquals(input, ScanPerspective.export(context, input, ScanPerspective.fullFrame))
            val output = ScanPerspective.export(context, input, corners)
            try {
                assertNotEquals(input, output)
                assertTrue(untouched.contentEquals(source.readBytes()))
                val decoded = context.contentResolver.openInputStream(output).use { BitmapFactory.decodeStream(it) }!!
                try {
                    assertTrue(decoded.width > 1400)
                    assertTrue(decoded.height > 950)
                    val left = decoded.getPixel(8, decoded.height / 2)
                    assertTrue(Color.red(left) > 210 && Color.blue(left) > 210)
                    val center = decoded.getPixel(decoded.width / 2, decoded.height / 2)
                    assertTrue(Color.red(center) > 180 && Color.green(center) < 80)
                } finally {
                    decoded.recycle()
                }
            } finally {
                context.contentResolver.delete(output, null, null)
            }
        } finally {
            source.delete()
        }
    }

    @Test fun previewAppliesExifRotation() = runBlocking {
        val bitmap = Bitmap.createBitmap(120, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        Canvas(bitmap).drawRect(0f, 0f, 60f, 64f, Paint().apply { color = Color.RED })
        val source = write("exif", bitmap)
        bitmap.recycle()
        try {
            ExifInterface(source.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val preview = ScanPerspective.preview(context, uri(source))
            try {
                assertEquals(64, preview.width)
                assertEquals(120, preview.height)
                assertTrue(Color.red(preview.getPixel(32, 25)) > 180)
                assertTrue(Color.blue(preview.getPixel(32, 95)) > 180)
            } finally {
                preview.recycle()
            }
        } finally {
            source.delete()
        }
    }

    private fun uri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private fun write(name: String, bitmap: Bitmap): File =
        File.createTempFile(name, ".jpg", context.cacheDir).apply {
            outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it) }
        }
}
