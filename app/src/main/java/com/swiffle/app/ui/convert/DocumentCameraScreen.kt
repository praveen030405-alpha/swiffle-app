package com.swiffle.app.ui.convert

import com.swiffle.app.ui.components.SwiffleBrandedLoadingIndicator

import android.net.Uri
import android.app.Activity
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import java.io.File

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import java.util.concurrent.atomic.AtomicBoolean


private data class PendingScan(val uri: Uri, val file: File)

enum class ScannerMode {
    DOCS,
    ID_CARD
}

enum class IdCardSide {
    FRONT,
    BACK
}

data class DetectedQuad(
    val pTL: Offset = Offset(0.10f, 0.18f),
    val pTR: Offset = Offset(0.90f, 0.18f),
    val pBR: Offset = Offset(0.90f, 0.82f),
    val pBL: Offset = Offset(0.10f, 0.82f),
    val isDetected: Boolean = false
)

private fun analyzeFrameForDocument(
    buffer: java.nio.ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
    rotationDegrees: Int
): DetectedQuad {
    // High-resolution 96x96 sampling grid
    val gridDim = 96
    val lum = IntArray(gridDim * gridDim)

    var minL = 255
    var maxL = 0

    for (gy in 0 until gridDim) {
        val sy = (gy * height / gridDim).coerceIn(0, height - 1)
        val rowOffset = sy * rowStride
        for (gx in 0 until gridDim) {
            val sx = (gx * width / gridDim).coerceIn(0, width - 1)
            val index = rowOffset + sx * pixelStride
            if (index < buffer.limit()) {
                val v = buffer.get(index).toInt() and 0xFF
                lum[gy * gridDim + gx] = v
                if (v < minL) minL = v
                if (v > maxL) maxL = v
            }
        }
    }

    // Dynamic contrast adaptation: adjusts to ambient indoor/desk lighting
    val dynamicRange = maxL - minL
    val edgeThreshold = (dynamicRange * 0.16f).toInt().coerceIn(12, 26)

    fun getScreenLum(normX: Float, normY: Float): Int {
        return when (rotationDegrees) {
            90 -> {
                val rotX = (normY * (gridDim - 1)).toInt().coerceIn(0, gridDim - 1)
                val rotY = ((1f - normX) * (gridDim - 1)).toInt().coerceIn(0, gridDim - 1)
                lum[rotY * gridDim + rotX]
            }
            270 -> {
                val rotX = ((1f - normY) * (gridDim - 1)).toInt().coerceIn(0, gridDim - 1)
                val rotY = (normX * (gridDim - 1)).toInt().coerceIn(0, gridDim - 1)
                lum[rotY * gridDim + rotX]
            }
            else -> {
                val gx = (normX * (gridDim - 1)).toInt().coerceIn(0, gridDim - 1)
                val gy = (normY * (gridDim - 1)).toInt().coerceIn(0, gridDim - 1)
                lum[gy * gridDim + gx]
            }
        }
    }

    // Multi-scanline radial edge search (7 lines per side)
    val testPoints = floatArrayOf(0.18f, 0.28f, 0.38f, 0.50f, 0.62f, 0.72f, 0.82f)
    val leftEdges = mutableListOf<Float>()
    val rightEdges = mutableListOf<Float>()
    val topEdges = mutableListOf<Float>()
    val bottomEdges = mutableListOf<Float>()

    // Horizontal scanlines for Left and Right boundaries
    for (y in testPoints) {
        var prev = getScreenLum(0.04f, y)
        for (step in 6..44) {
            val x = step / 100f
            val curr = getScreenLum(x, y)
            if (kotlin.math.abs(curr - prev) >= edgeThreshold) {
                leftEdges.add(x)
                break
            }
            prev = curr
        }

        prev = getScreenLum(0.96f, y)
        for (step in 6..44) {
            val x = 1f - (step / 100f)
            val curr = getScreenLum(x, y)
            if (kotlin.math.abs(curr - prev) >= edgeThreshold) {
                rightEdges.add(x)
                break
            }
            prev = curr
        }
    }

    // Vertical scanlines for Top and Bottom boundaries
    for (x in testPoints) {
        var prev = getScreenLum(x, 0.08f)
        for (step in 8..44) {
            val y = step / 100f
            val curr = getScreenLum(x, y)
            if (kotlin.math.abs(curr - prev) >= edgeThreshold) {
                topEdges.add(y)
                break
            }
            prev = curr
        }

        prev = getScreenLum(x, 0.92f)
        for (step in 8..44) {
            val y = 1f - (step / 100f)
            val curr = getScreenLum(x, y)
            if (kotlin.math.abs(curr - prev) >= edgeThreshold) {
                bottomEdges.add(y)
                break
            }
            prev = curr
        }
    }

    // Robust multi-side boundary convergence (require at least 2 edges on each side)
    if (leftEdges.size >= 2 && rightEdges.size >= 2 && topEdges.size >= 2 && bottomEdges.size >= 2) {
        leftEdges.sort()
        rightEdges.sort()
        topEdges.sort()
        bottomEdges.sort()

        // Use median to reject corner shadows or finger clipping
        val foundLeft = leftEdges[leftEdges.size / 2].coerceIn(0.05f, 0.40f)
        val foundRight = rightEdges[rightEdges.size / 2].coerceIn(0.60f, 0.95f)
        val foundTop = topEdges[topEdges.size / 2].coerceIn(0.08f, 0.42f)
        val foundBottom = bottomEdges[bottomEdges.size / 2].coerceIn(0.58f, 0.92f)

        val docWidth = foundRight - foundLeft
        val docHeight = foundBottom - foundTop

        if (docWidth >= 0.28f && docHeight >= 0.28f) {
            // Perspective corner fitting: top width vs bottom width
            val leftTop = leftEdges.first().coerceIn(foundLeft - 0.04f, foundLeft + 0.04f)
            val leftBottom = leftEdges.last().coerceIn(foundLeft - 0.04f, foundLeft + 0.04f)
            val rightTop = rightEdges.first().coerceIn(foundRight - 0.04f, foundRight + 0.04f)
            val rightBottom = rightEdges.last().coerceIn(foundRight - 0.04f, foundRight + 0.04f)

            return DetectedQuad(
                pTL = Offset(leftTop, foundTop),
                pTR = Offset(rightTop, foundTop),
                pBR = Offset(rightBottom, foundBottom),
                pBL = Offset(leftBottom, foundBottom),
                isDetected = true
            )
        }
    }

    return DetectedQuad(isDetected = false)
}

@Composable
fun FluentCameraScannerSheet(
    initialMode: ScannerMode = ScannerMode.DOCS,
    replaceSinglePage: Boolean = false,
    onCapture: (Uri) -> Unit,
    onChoosePhotos: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val context        = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic         = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val active = remember { AtomicBoolean(true) }


    // The camera stays dark around the viewfinder in both app themes.
    val brandAccent = Color(0xFFFFA6C3)
    val chrome = Color(0xFF161619)
    val muted = Color(0xFFC4BFC4)

    var scannerMode by remember { mutableStateOf(initialMode) }
    var currentIdSide by remember { mutableStateOf(IdCardSide.FRONT) }

    var imageCapture: ImageCapture? by remember { mutableStateOf(null) }
    var cameraControl: CameraControl? by remember { mutableStateOf(null) }
    var isTorchOn by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf(false) }
    var cameraGeneration by remember { mutableIntStateOf(0) }
    var waitingForDifferentPage by remember { mutableStateOf(false) }
    var lastCaptureQuad by remember { mutableStateOf<DetectedQuad?>(null) }
    var isAutoCapture by remember { mutableStateOf(false) }
    var capturedCount by remember { mutableIntStateOf(0) }
    var lastCapturedUri by remember { mutableStateOf<Uri?>(null) }
    var isCapturingNow by remember { mutableStateOf(false) }
    var launchingAutoCrop by remember { mutableStateOf(false) }
    var pendingScan by remember { mutableStateOf<PendingScan?>(null) }
    // The live viewfinder chrome is dark, but the scan editor follows the app theme.
    val useDarkBarIcons = pendingScan != null && !com.swiffle.app.theme.ThemeManager.isDarkThemeActive()
    DisposableEffect(context, useDarkBarIcons) {
        val window = (context as? Activity)?.window
        val systemBars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val wasLightStatus = systemBars?.isAppearanceLightStatusBars
        val wasLightNav = systemBars?.isAppearanceLightNavigationBars
        systemBars?.isAppearanceLightStatusBars = useDarkBarIcons
        systemBars?.isAppearanceLightNavigationBars = useDarkBarIcons
        onDispose {
            wasLightStatus?.let { systemBars?.isAppearanceLightStatusBars = it }
            wasLightNav?.let { systemBars?.isAppearanceLightNavigationBars = it }
        }
    }
    val scanUnderReview = remember { AtomicBoolean(false) }
    BackHandler(enabled = isCapturingNow) {}

    // Dynamic Document Detection & Tracking
    var detectedQuad by remember { mutableStateOf(DetectedQuad()) }
    var consecutiveDetections by remember { mutableIntStateOf(0) }
    var isDocStable by remember { mutableStateOf(false) }
    var stableStartTime by remember { mutableLongStateOf(0L) }
    var lastAutoCaptureTime by remember { mutableLongStateOf(0L) }
    var previousQuad by remember { mutableStateOf<DetectedQuad?>(null) }

    // Subtle White Camera Shutter Flash Animation
    val flashAnim = remember { Animatable(0f) }

    // Google Play Services ML Kit Document Scanner Launcher (Industry-Leading AI Scanning)
    val gmsScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (!active.get()) return@rememberLauncherForActivityResult
        launchingAutoCrop = false
        if (activityResult.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(activityResult.data)
            val pages = scanResult?.pages
            if (!pages.isNullOrEmpty()) {
                pages.forEach { page ->
                    onCapture(page.imageUri)
                    capturedCount++
                }
                Toast.makeText(context, "${pages.size} page(s) captured with AI", Toast.LENGTH_SHORT).show()
                onClose()
            }
        }
    }

    val launchGmsAiScanner = {
        val activity = context as? Activity
        if (activity != null && !launchingAutoCrop) {
            launchingAutoCrop = true
            try {
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(100)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()

                val scanner = GmsDocumentScanning.getClient(options)
                scanner.getStartScanIntent(activity)
                    .addOnSuccessListener { intentSender ->
                        if (!active.get()) return@addOnSuccessListener
                        gmsScannerLauncher.launch(
                            IntentSenderRequest.Builder(intentSender).build()
                        )
                    }
                    .addOnFailureListener { e ->
                        if (!active.get()) return@addOnFailureListener
                        launchingAutoCrop = false
                        Toast.makeText(context, "AI Scanner: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
            } catch (e: Exception) {
                launchingAutoCrop = false
                Toast.makeText(context, "AI Scanner unavailable: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Analysis single-thread executor
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val unbindCamera = remember { arrayOfNulls<() -> Unit>(1) }
    DisposableEffect(Unit) {
        onDispose {
            active.set(false)
            pendingScan?.file?.delete()
            unbindCamera[0]?.invoke()
            analysisExecutor.shutdown()
        }
    }

    fun triggerPhotoCapture() {
        val ic = imageCapture ?: return
        if (isCapturingNow || pendingScan != null || launchingAutoCrop || !active.get()) return
        lastCaptureQuad = detectedQuad.takeIf { it.isDetected }
        waitingForDifferentPage = lastCaptureQuad != null
        isCapturingNow = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        // Shutter flash scrim (180ms)
        coroutineScope.launch {
            flashAnim.snapTo(0.85f)
            flashAnim.animateTo(0f, animationSpec = tween(180, easing = LinearOutSlowInEasing))
        }

        val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val photoFile = File(cameraDir, "scan_${System.currentTimeMillis()}.jpg")
        val opt = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        ic.takePicture(opt, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                if (!active.get()) {
                    photoFile.delete()
                    return
                }
                val uri = try {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                } catch (e: IllegalArgumentException) {
                    photoFile.delete()
                    isCapturingNow = false
                    waitingForDifferentPage = false
                    Toast.makeText(context, "Could not open the captured image. Try again.", Toast.LENGTH_SHORT).show()
                    return
                }
                // A shutter event is provisional. Only the user's review action adds it to the PDF.
                scanUnderReview.set(true)
                pendingScan = PendingScan(uri, photoFile)
                isCapturingNow = false
            }
            override fun onError(exc: ImageCaptureException) {
                photoFile.delete()
                if (!active.get()) return
                isCapturingNow = false
                waitingForDifferentPage = false
                Toast.makeText(context, "Could not capture the page. Try again.", Toast.LENGTH_SHORT).show()
            }
        })
    }

    fun retryCamera() {
        unbindCamera[0]?.invoke()
        unbindCamera[0] = null
        cameraControl = null
        imageCapture = null
        cameraError = false
        hasTorch = false
        isTorchOn = false
        detectedQuad = DetectedQuad()
        cameraGeneration++
    }

    // Auto-capture watcher
    LaunchedEffect(detectedQuad, isAutoCapture, isCapturingNow, launchingAutoCrop, pendingScan) {
        if (!isAutoCapture || isCapturingNow || launchingAutoCrop || pendingScan != null) {
            isDocStable = false
            stableStartTime = 0L
            return@LaunchedEffect
        }

        if (waitingForDifferentPage) {
            val prior = lastCaptureQuad
            if (!detectedQuad.isDetected ||
                (prior != null && (detectedQuad.pTL - prior.pTL).getDistance() +
                    (detectedQuad.pBR - prior.pBR).getDistance() > 0.14f)
            ) waitingForDifferentPage = false
            isDocStable = false
            stableStartTime = 0L
            return@LaunchedEffect
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastAutoCaptureTime < 2400L) {
            isDocStable = false
            return@LaunchedEffect
        }

        if (detectedQuad.isDetected) {
            val prior = previousQuad
            previousQuad = detectedQuad
            val change = prior?.let {
                maxOf(
                    (detectedQuad.pTL - it.pTL).getDistance(),
                    (detectedQuad.pTR - it.pTR).getDistance(),
                    (detectedQuad.pBR - it.pBR).getDistance(),
                    (detectedQuad.pBL - it.pBL).getDistance()
                )
            } ?: Float.POSITIVE_INFINITY

            if (change < 0.025f) {
                if (stableStartTime == 0L) {
                    stableStartTime = now
                } else if (now - stableStartTime >= 700L) {
                    isDocStable = true
                    lastAutoCaptureTime = now
                    stableStartTime = 0L
                    triggerPhotoCapture()
                } else {
                    isDocStable = (now - stableStartTime >= 300L)
                }
            } else {
                stableStartTime = now
                isDocStable = false
            }
        } else {
            previousQuad = null
            isDocStable = false
            stableStartTime = 0L
        }
    }

    // Smooth physics springs for live corners
    val animTLX by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pTL.x else 0.10f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "tlx")
    val animTLY by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pTL.y else 0.18f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "tly")
    val animTRX by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pTR.x else 0.90f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "trx")
    val animTRY by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pTR.y else 0.18f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "try")
    val animBRX by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pBR.x else 0.90f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "brx")
    val animBRY by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pBR.y else 0.82f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "bry")
    val animBLX by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pBL.x else 0.10f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "blx")
    val animBLY by animateFloatAsState(if (detectedQuad.isDetected) detectedQuad.pBL.y else 0.82f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow), label = "bly")

    val configuration = LocalConfiguration.current
    val compact = configuration.screenHeightDp < 500
    val status = when {
        cameraError -> "Camera unavailable"
        imageCapture == null -> "Starting camera…"
        isCapturingNow -> "Capturing…"
        launchingAutoCrop -> "Opening auto crop…"
        scannerMode == ScannerMode.ID_CARD && currentIdSide == IdCardSide.BACK -> "Turn the card over"
        waitingForDifferentPage && isAutoCapture -> "Move to the next page"
        isDocStable && isAutoCapture -> "Hold steady"
        detectedQuad.isDetected -> "Edges detected"
        else -> "Fit the page inside the guides"
    }

    Box(Modifier.fillMaxSize().background(chrome)) {
    Column(Modifier.fillMaxSize()
        .then(if (pendingScan != null) Modifier.clearAndSetSemantics {} else Modifier)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 54.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClose, enabled = !isCapturingNow) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close camera", tint = Color.White)
            }
            Text(when {
                replaceSinglePage -> "Retake page"
                scannerMode == ScannerMode.DOCS -> "Scan document"
                else -> "Scan ID"
            },
                Modifier.weight(1f).padding(start = 4.dp), color = Color.White,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (compact && !replaceSinglePage) TextButton(
                onClick = {
                    scannerMode = if (scannerMode == ScannerMode.DOCS) ScannerMode.ID_CARD else ScannerMode.DOCS
                    currentIdSide = IdCardSide.FRONT
                }, enabled = capturedCount == 0 && !isCapturingNow
            ) { Text(if (scannerMode == ScannerMode.DOCS) "Document" else "ID card", color = brandAccent) }
            TextButton(
                onClick = {
                    isAutoCapture = !isAutoCapture
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                enabled = !isCapturingNow && imageCapture != null,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    contentDescription = if (isAutoCapture) "Auto capture on. Switch to manual" else "Manual capture. Switch to auto"
                }
            ) {
                Text(if (isAutoCapture) "Auto" else "Manual", color = if (isAutoCapture) brandAccent else muted)
            }
            IconButton(
                onClick = {
                    val next = !isTorchOn
                    val future = cameraControl?.enableTorch(next) ?: return@IconButton
                    future.addListener({
                        runCatching { future.get() }.onSuccess { if (active.get()) isTorchOn = next }
                    }, ContextCompat.getMainExecutor(context))
                },
                enabled = hasTorch && !isCapturingNow
            ) {
                Icon(ScanTorch, if (isTorchOn) "Turn light off" else "Turn light on",
                    tint = if (!hasTorch) muted.copy(alpha = 0.70f) else if (isTorchOn) brandAccent else Color.White)
            }
        }

        // ── 2. CENTER VIEWPORT (Camera Viewfinder with Boundary Clipping) ──
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .background(Color.Black)
        ) {

            // CameraX Viewfinder with Real-Time Frame Analysis
            val generation = cameraGeneration
            key(generation) { AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        // TextureView lets the smooth Compose route transition keep the preview
                        // clipped and composited with guides instead of punching through it.
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                    val camFuture = ProcessCameraProvider.getInstance(ctx)
                    camFuture.addListener({
                        if (!active.get() || generation != cameraGeneration) return@addListener
                        val provider = runCatching { camFuture.get() }.getOrElse {
                            cameraError = true
                            return@addListener
                        }
                        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val ic = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                            .setJpegQuality(100)
                            .build()

                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()

                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            try {
                                if (scanUnderReview.get()) return@setAnalyzer
                                val img = imageProxy.image
                                if (img != null && img.planes.isNotEmpty()) {
                                    val plane = img.planes[0]
                                    val quad = analyzeFrameForDocument(
                                        plane.buffer,
                                        imageProxy.width,
                                        imageProxy.height,
                                        plane.rowStride,
                                        plane.pixelStride,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    if (quad.isDetected) {
                                        consecutiveDetections++
                                        if (consecutiveDetections >= 2) {
                                            detectedQuad = quad
                                        }
                                    } else {
                                        consecutiveDetections = 0
                                        detectedQuad = DetectedQuad(isDetected = false)
                                    }
                                }
                            } catch (_: Exception) {} finally {
                                imageProxy.close()
                            }
                        }

                        try {
                            val camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                ic,
                                analysis
                            )
                            cameraControl = camera.cameraControl
                            hasTorch = camera.cameraInfo.hasFlashUnit()
                            imageCapture = ic
                            unbindCamera[0] = { provider.unbind(preview, ic, analysis) }
                        } catch (_: Exception) {
                            cameraError = true
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                },
                modifier = Modifier.fillMaxSize()
            ) }

            // Live Dynamic Document Contour Overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                val pTL = Offset(animTLX * w, animTLY * h)
                val pTR = Offset(animTRX * w, animTRY * h)
                val pBR = Offset(animBRX * w, animBRY * h)
                val pBL = Offset(animBLX * w, animBLY * h)

                val docPath = Path().apply {
                    moveTo(pTL.x, pTL.y)
                    lineTo(pTR.x, pTR.y)
                    lineTo(pBR.x, pBR.y)
                    lineTo(pBL.x, pBL.y)
                    close()
                }

                val activeColor = if (isDocStable) Color(0xFF93E3B6) else brandAccent

                if (detectedQuad.isDetected) {
                    drawPath(docPath, color = activeColor.copy(alpha = if (isDocStable) 0.11f else 0.05f))
                    drawPath(
                        docPath,
                        color = activeColor,
                        style = Stroke(width = if (isDocStable) 3.5.dp.toPx() else 2.5.dp.toPx())
                    )

                    val bracketLen = 26.dp.toPx()
                    val sw = 3.5.dp.toPx()
                    val bColor = activeColor

                    // 4 Anchor Brackets
                    drawLine(bColor, pTL, pTL + Offset(bracketLen, 0f), sw)
                    drawLine(bColor, pTL, pTL + Offset(0f, bracketLen), sw)
                    drawCircle(Color.White, 4.dp.toPx(), pTL)
                    drawCircle(bColor, 2.5.dp.toPx(), pTL)

                    drawLine(bColor, pTR, pTR + Offset(-bracketLen, 0f), sw)
                    drawLine(bColor, pTR, pTR + Offset(0f, bracketLen), sw)
                    drawCircle(Color.White, 4.dp.toPx(), pTR)
                    drawCircle(bColor, 2.5.dp.toPx(), pTR)

                    drawLine(bColor, pBR, pBR + Offset(-bracketLen, 0f), sw)
                    drawLine(bColor, pBR, pBR + Offset(0f, -bracketLen), sw)
                    drawCircle(Color.White, 4.dp.toPx(), pBR)
                    drawCircle(bColor, 2.5.dp.toPx(), pBR)

                    drawLine(bColor, pBL, pBL + Offset(bracketLen, 0f), sw)
                    drawLine(bColor, pBL, pBL + Offset(0f, -bracketLen), sw)
                    drawCircle(Color.White, 4.dp.toPx(), pBL)
                    drawCircle(bColor, 2.5.dp.toPx(), pBL)
                } else if (!cameraError) {
                    val corner = 20.dp.toPx()
                    val width = 2.dp.toPx()
                    listOf(
                        Triple(pTL, 1f, 1f), Triple(pTR, -1f, 1f),
                        Triple(pBR, -1f, -1f), Triple(pBL, 1f, -1f)
                    ).forEach { (point, x, y) ->
                        drawLine(Color.White.copy(alpha = 0.76f), point, point + Offset(x * corner, 0f), width, StrokeCap.Round)
                        drawLine(Color.White.copy(alpha = 0.76f), point, point + Offset(0f, y * corner), width, StrokeCap.Round)
                    }
                }
            }

            if (flashAnim.value > 0.01f) {
                Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAnim.value * 0.42f)))
            }
            if (imageCapture == null && !cameraError) {
                SwiffleBrandedLoadingIndicator(Modifier.align(Alignment.Center), size = 42.dp,
                    label = null, tint = brandAccent)
            }
            if (cameraError) {
                Surface(
                    modifier = Modifier.align(Alignment.Center).padding(14.dp).widthIn(max = 310.dp),
                    color = chrome, shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Camera unavailable", color = Color.White, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        if (!compact) Text(
                            if (onChoosePhotos != null) "Try again or use photos already on this device." else "Close any other app using the camera and try again.",
                            color = muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = ::retryCamera, modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = brandAccent)) { Text("Try again") }
                    }
                }
            } else Surface(
                modifier = Modifier.align(if (compact) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = Color(0xDA161619), shape = RoundedCornerShape(20.dp)
            ) {
                Text(status, Modifier.padding(horizontal = 13.dp, vertical = 7.dp), color = Color.White,
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }

        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp)) {
            if (!compact && !replaceSinglePage) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { scannerMode = ScannerMode.DOCS; currentIdSide = IdCardSide.FRONT },
                        enabled = capturedCount == 0 && !isCapturingNow, modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Document", color = if (scannerMode == ScannerMode.DOCS) brandAccent else muted) }
                    TextButton(
                        onClick = { scannerMode = ScannerMode.ID_CARD; currentIdSide = IdCardSide.FRONT },
                        enabled = capturedCount == 0 && !isCapturingNow, modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("ID card", color = if (scannerMode == ScannerMode.ID_CARD) brandAccent else muted) }
                    if (onChoosePhotos != null) TextButton(
                        onClick = { launchGmsAiScanner() }, enabled = !isCapturingNow && !launchingAutoCrop,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Google scan", color = muted) }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (!replaceSinglePage) TextButton(
                        onClick = { if (onChoosePhotos != null) onChoosePhotos() else launchGmsAiScanner() },
                        enabled = !isCapturingNow && !launchingAutoCrop,
                        modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(if (onChoosePhotos == null) ScanFrame else ScanPhotos, null, tint = brandAccent, modifier = Modifier.size(21.dp))
                            Text(if (onChoosePhotos == null) "Google scan" else "Choose images", color = muted, style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center)
                        }
                    }
                }
                Surface(
                    onClick = { triggerPhotoCapture() },
                    enabled = imageCapture != null && !isCapturingNow && !launchingAutoCrop,
                    shape = CircleShape, color = Color.Transparent,
                    border = BorderStroke(2.dp, if (imageCapture != null) Color.White else muted.copy(alpha = 0.50f)),
                    modifier = Modifier.size(if (compact) 64.dp else 72.dp)
                        .testTag("document_camera_shutter").semantics { contentDescription = "Capture page" }
                ) {
                    Box(Modifier.padding(6.dp).fillMaxSize(), contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(
                            if (imageCapture != null && !isCapturingNow) Color.White else muted.copy(alpha = 0.38f)
                        ))
                        if (isCapturingNow) CircularProgressIndicator(Modifier.size(22.dp), color = Color(0xFF161619), strokeWidth = 2.dp)
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (!replaceSinglePage) TextButton(
                        onClick = { onClose() },
                        enabled = capturedCount > 0 && !isCapturingNow,
                        modifier = Modifier.heightIn(min = 48.dp).semantics {
                            contentDescription = "Review $capturedCount captured pages"
                        }, contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.size(33.dp, 25.dp).clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF29292D)), contentAlignment = Alignment.Center) {
                                if (lastCapturedUri != null) {
                                    AsyncImage(lastCapturedUri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else Icon(ScanStack, null, tint = muted, modifier = Modifier.size(18.dp))
                            }
                            Text("Review · $capturedCount", color = if (capturedCount > 0) Color.White else muted.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
    pendingScan?.let { candidate ->
        fun retake() {
            if (pendingScan !== candidate) return
            pendingScan = null
            scanUnderReview.set(false)
            candidate.file.delete()
            waitingForDifferentPage = false
            previousQuad = null
            stableStartTime = 0L
            lastAutoCaptureTime = android.os.SystemClock.elapsedRealtime()
        }
        ScanPageReview(
            uri = candidate.uri,
            replacing = replaceSinglePage,
            onRetake = ::retake,
            onAddPage = { pageUri ->
                if (pendingScan === candidate && active.get()) {
                    pendingScan = null
                    scanUnderReview.set(false)
                    if (pageUri != candidate.uri) candidate.file.delete()
                    onCapture(pageUri)
                    lastCapturedUri = pageUri
                    capturedCount++
                    if (replaceSinglePage) {
                        isAutoCapture = false
                        onClose()
                    } else if (scannerMode == ScannerMode.ID_CARD && currentIdSide == IdCardSide.FRONT) {
                        currentIdSide = IdCardSide.BACK
                        waitingForDifferentPage = lastCaptureQuad != null
                    } else if (scannerMode == ScannerMode.ID_CARD) {
                        isAutoCapture = false
                        onClose()
                    }
                }
            }
        )
    }
    }
}

private fun scanVector(name: String, svgPath: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = PathParser().parsePathString(svgPath).toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        ).build()

private val ScanTorch = scanVector("Torch",
    "M9 3h6v3l2 4-3 4v6a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1v-6l-3-4 2-4V3z M7 10h10 M12 16v2")
private val ScanFrame = scanVector("Auto crop",
    "M4 9V6a2 2 0 0 1 2-2h3 M15 4h3a2 2 0 0 1 2 2v3 M20 15v3a2 2 0 0 1-2 2h-3 M9 20H6a2 2 0 0 1-2-2v-3 M12 8l1 3 3 1-3 1-1 3-1-3-3-1 3-1 1-3z")
private val ScanStack = scanVector("Pages",
    "M8 3h11a1 1 0 0 1 1 1v12 M5 7h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2z M7 12h6 M7 16h6")
private val ScanPhotos = scanVector("Photos",
    "M4 4h16a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z M3 16l6-6 4 4 3-3 5 5 M8 8h.01")
