package com.swiffle.app.ui.canvas

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * Records PDF draw commands once. Only the pill crop is rasterized into a blurred
 * buffer; the much larger source layer is never blurred or read back as a bitmap.
 */
internal class PdfPillBackdrop(private val source: GraphicsLayer) {
    private var sourceOrigin by mutableStateOf(Offset.Unspecified)
    private var sourceScreenOrigin by mutableStateOf(Offset.Unspecified)

    fun recordSource(): Modifier = Modifier
        .onGloballyPositioned {
            sourceOrigin = it.positionInRoot()
            sourceScreenOrigin = it.localToScreen(Offset.Zero)
        }
        .drawWithContent {
            source.record { this@drawWithContent.drawContent() }
            drawLayer(source)
        }

    @Composable
    fun cropBehind(onScreen: Boolean = false, blurRadius: Dp = 14.dp): Modifier {
        val filteredCrop = rememberGraphicsLayer()
        val radius = with(LocalDensity.current) { blurRadius.toPx() }
        val renderEffect = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
        var cropOrigin by remember { mutableStateOf(Offset.Unspecified) }
        return Modifier
            .onGloballyPositioned {
                cropOrigin = if (onScreen) it.localToScreen(Offset.Zero) else it.positionInRoot()
            }
            .drawWithContent {
                val src = if (onScreen) sourceScreenOrigin else sourceOrigin
                val dst = cropOrigin
                if (src.isSpecified && dst.isSpecified && source.size != IntSize.Zero &&
                    size.width > 0f && size.height > 0f
                ) {
                    val delta = dst - src
                    val padding = ceil(radius * 2f)
                    val cropSize = IntSize(
                        ceil(size.width + padding * 2f).toInt(),
                        ceil(size.height + padding * 2f).toInt()
                    )
                    filteredCrop.renderEffect = renderEffect
                    filteredCrop.record(size = cropSize) {
                        clipRect {
                            translate(padding - delta.x, padding - delta.y) { drawLayer(source) }
                        }
                    }
                    translate(-padding, -padding) { drawLayer(filteredCrop) }
                }
                drawContent()
            }
    }
}

@Composable
internal fun rememberPdfPillBackdrop(enabled: Boolean): PdfPillBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !LocalView.current.isHardwareAccelerated) {
        return null
    }
    val source = rememberGraphicsLayer()
    return remember(source) { PdfPillBackdrop(source) }
}
