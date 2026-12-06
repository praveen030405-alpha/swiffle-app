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
import androidx.core.view.doOnLayout
import coil.compose.AsyncImage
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


private data class PendingScan(val uri: Uri, val file: File, val shutterCorners: List<Offset>?)
private data class ObservedPage(val quad: DetectedQuad, val atMs: Long)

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
    val isDetected: Boolean = false,
    val edgeSharpness: Float = 1f,
)

private data class FrameEdge(val along: Float, val across: Float, val strength: Int, val sharpness: Float)
private data class FrameLine(val slope: Float, val intercept: Float, val sharpness: Float)

internal fun analyzeFrameForDocument(
    buffer: java.nio.ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
    rotationDegrees: Int
): DetectedQuad {
    if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return DetectedQuad()
    val grid = 120
    val high = grid - 1
    val gray = IntArray(grid * grid)
    var lowLuma = 255
    var highLuma = 0
    val start = buffer.position()
    for (y in 0 until grid) for (x in 0 until grid) {
        val i = start + (y * height / grid) * rowStride + (x * width / grid) * pixelStride
        if (i !in start until buffer.limit()) return DetectedQuad()
        val luma = buffer.get(i).toInt() and 255
        gray[y * grid + x] = luma
        lowLuma = minOf(lowLuma, luma)
        highLuma = maxOf(highLuma, luma)
    }
    val dynamicRange = highLuma - lowLuma
    if (dynamicRange < 30) return DetectedQuad()
    val minimumEdge = (dynamicRange * 0.135f).toInt().coerceIn(12, 30)
    fun lum(px: Float, py: Float): Int {
        val x = (px * high).toInt().coerceIn(0, high)
        val y = (py * high).toInt().coerceIn(0, high)
        return when (rotationDegrees) {
            90 -> gray[(high - x) * grid + y]
            180 -> gray[(high - y) * grid + (high - x)]
            270 -> gray[x * grid + (high - y)]
            else -> gray[y * grid + x]
        }
    }
    val scanlines = floatArrayOf(.16f, .235f, .31f, .405f, .50f, .595f, .69f, .765f, .84f)
    fun probe(verticalEdge: Boolean, fromFarEdge: Boolean): List<FrameEdge> = buildList {
        for (along in scanlines) {
            fun read(inward: Float): Int {
                val across = if (fromFarEdge) 1f - inward else inward
                return if (verticalEdge) lum(across, along) else lum(along, across)
            }
            for (step in 3..52) {
                val before = (step - 1) / grid.toFloat()
                val after = (step + 1) / grid.toFloat()
                val strength = read(after) - read(before)
                if (kotlin.math.abs(strength) < minimumEdge) continue
                // Require a narrow, lasting transition, not a lone bright pixel.
                val shoulder = read((step + 3) / grid.toFloat()) - read((step - 2) / grid.toFloat())
                if (kotlin.math.abs(shoulder) < minimumEdge || shoulder * strength <= 0) continue
                // Refine within the same border instead of following the first quantized luma hit.
                var bestStep = step
                var bestStrength = strength
                for (neighbor in step + 1..minOf(step + 2, 52)) {
                    val delta = read((neighbor + 1) / grid.toFloat()) - read((neighbor - 1) / grid.toFloat())
                    if (delta * strength > 0 && kotlin.math.abs(delta) > kotlin.math.abs(bestStrength)) {
                        bestStep = neighbor
                        bestStrength = delta
                    }
                }
                val wide = read((bestStep + 3) / grid.toFloat()) - read((bestStep - 2) / grid.toFloat())
                val sharpness = if (wide * bestStrength > 0)
                    kotlin.math.abs(bestStrength.toFloat() / wide).coerceAtMost(1f) else 0f
                val position = bestStep / grid.toFloat()
                add(FrameEdge(along, if (fromFarEdge) 1f - position else position, bestStrength, sharpness))
                break
            }
        }
    }
    val sides = listOf(probe(true, false), probe(false, false), probe(true, true), probe(false, true))
    val positive = sides.sumOf { side -> side.count { it.strength > 0 } }
    val isLightPage = positive * 2 >= sides.sumOf { it.size }
    fun fit(samples: List<FrameEdge>): FrameLine? {
        val same = samples.filter { (it.strength > 0) == isLightPage }
        if (same.size < 4) return null
        var inliers = emptyList<FrameEdge>()
        for (i in same.indices) for (j in i + 1 until same.size) {
            val first = same[i]
            val second = same[j]
            if (second.along - first.along < .21f) continue
            val gradient = (second.across - first.across) / (second.along - first.along)
            if (kotlin.math.abs(gradient) > .60f) continue
            val base = first.across - gradient * first.along
            val candidate = same.filter { kotlin.math.abs(gradient * it.along + base - it.across) < .025f }
            if (candidate.size > inliers.size) inliers = candidate
        }
        if (inliers.size < 4 || inliers.last().along - inliers.first().along < .26f) return null
        val x = inliers.map { it.along }.average().toFloat()
        val y = inliers.map { it.across }.average().toFloat()
        val variance = inliers.sumOf { ((it.along - x) * (it.along - x)).toDouble() }.toFloat()
        if (variance <= .0001f) return null
        val slope = inliers.sumOf { ((it.along - x) * (it.across - y)).toDouble() }.toFloat() / variance
        return FrameLine(slope, y - slope * x, inliers.map { it.sharpness }.sorted()[inliers.size / 2])
    }
    val left = fit(sides[0]) ?: return DetectedQuad()
    val top = fit(sides[1]) ?: return DetectedQuad()
    val right = fit(sides[2]) ?: return DetectedQuad()
    val bottom = fit(sides[3]) ?: return DetectedQuad()
    fun intersection(vertical: FrameLine, horizontal: FrameLine): Offset {
        val x = (vertical.slope * horizontal.intercept + vertical.intercept) /
            (1f - vertical.slope * horizontal.slope)
        return Offset(x, horizontal.slope * x + horizontal.intercept)
    }
    val tl = intersection(left, top)
    val tr = intersection(right, top)
    val br = intersection(right, bottom)
    val bl = intersection(left, bottom)
    val points = listOf(tl, tr, br, bl)
    if (!points.all { it.x in 0.018f..0.982f && it.y in 0.018f..0.982f } ||
        minOf(tr.x - tl.x, br.x - bl.x, bl.y - tl.y, br.y - tr.y) < .29f ||
        !ScanPerspective.valid(points)
    ) return DetectedQuad()
    val sharpness = listOf(left, top, right, bottom).map { it.sharpness }.sorted()[1]
    return DetectedQuad(tl, tr, br, bl, true, sharpness)
}

@Composable
fun FluentCameraScannerSheet(
    initialMode: ScannerMode = ScannerMode.DOCS,
    replaceSinglePage: Boolean = false,
    enableAutoByDefault: Boolean = false,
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
    var isAutoCapture by remember { mutableStateOf(enableAutoByDefault && !replaceSinglePage && initialMode == ScannerMode.DOCS) }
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
    val lastSeenPage = remember { arrayOfNulls<ObservedPage>(1) }
    val scanGate = remember { ScanAutoCaptureGate() }
    var isDocStable by remember { mutableStateOf(false) }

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

    fun triggerPhotoCapture(automatic: Boolean = false, sharpFrame: DetectedQuad? = null) {
        val ic = imageCapture ?: return
        if (automatic && (sharpFrame == null || sharpFrame.edgeSharpness < .60f)) return
        if (isCapturingNow || pendingScan != null || launchingAutoCrop || !active.get()) return
        val now = android.os.SystemClock.elapsedRealtime()
        val captureQuad = sharpFrame ?: lastSeenPage[0]?.takeIf { now - it.atMs in 0..220L }?.quad
        val shutterCorners = captureQuad?.points()?.takeIf(ScanPerspective::valid)
        lastSeenPage[0] = null
        scanGate.captured(captureQuad, now)
        waitingForDifferentPage = captureQuad != null
        isCapturingNow = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        // Shutter flash scrim (180ms)
        coroutineScope.launch {
            flashAnim.snapTo(0.36f)
            flashAnim.animateTo(0f, animationSpec = tween(150, easing = LinearOutSlowInEasing))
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
                    scanGate.retake(android.os.SystemClock.elapsedRealtime())
                    Toast.makeText(context, "Could not open the captured image. Try again.", Toast.LENGTH_SHORT).show()
                    return
                }
                // A shutter event is provisional. Only the user's review action adds it to the PDF.
                scanUnderReview.set(true)
                pendingScan = PendingScan(uri, photoFile, shutterCorners)
                isCapturingNow = false
            }
            override fun onError(exc: ImageCaptureException) {
                photoFile.delete()
                if (!active.get()) return
                isCapturingNow = false
                waitingForDifferentPage = false
                scanGate.retake(android.os.SystemClock.elapsedRealtime())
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
        lastSeenPage[0] = null
        waitingForDifferentPage = false
        scanGate.retake(android.os.SystemClock.elapsedRealtime())
        cameraGeneration++
    }

    fun onAnalysisFrame(raw: DetectedQuad?, timestamp: Long) {
        if (isCapturingNow || pendingScan != null || launchingAutoCrop) {
            scanGate.resetHold()
            return
        }
        val age = android.os.SystemClock.elapsedRealtime() - timestamp
        if (age !in 0..220L) return
        // CameraX crops the saved JPEG and analysis to the same sensor region.
        val frame = raw?.takeIf { it.isDetected && ScanPerspective.valid(it.points()) }
        if (frame != null) lastSeenPage[0] = ObservedPage(frame, timestamp)
        val readiness = scanGate.observe(frame, timestamp, autoEnabled = isAutoCapture && imageCapture != null)
        detectedQuad = scanGate.displayedQuad ?: DetectedQuad()
        waitingForDifferentPage = readiness == ScanReadiness.CHANGE_PAGE
        isDocStable = readiness == ScanReadiness.STEADY || readiness == ScanReadiness.CAPTURE
        if (readiness == ScanReadiness.CAPTURE && age <= 125L) {
            triggerPhotoCapture(automatic = true, sharpFrame = frame)
        }
    }

    val configuration = LocalConfiguration.current
    val compact = configuration.screenHeightDp < 500
    val status = when {
        cameraError -> "Camera unavailable"
        imageCapture == null -> "Starting camera…"
        isCapturingNow -> "Capturing…"
        launchingAutoCrop -> "Opening auto crop…"
        scannerMode == ScannerMode.ID_CARD && currentIdSide == IdCardSide.BACK -> "Turn the card over"
        waitingForDifferentPage && isAutoCapture -> "Move to the next page"
        isDocStable && isAutoCapture -> "Page ready"
        detectedQuad.isDetected -> "Edges detected"
        else -> "Point the camera at a page"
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
                    scanGate.resetHold()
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
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val camFuture = ProcessCameraProvider.getInstance(ctx)
                    previewView.doOnLayout {
                    camFuture.addListener({
                        if (!active.get() || generation != cameraGeneration) return@addListener
                        val provider = runCatching { camFuture.get() }.getOrElse {
                            cameraError = true
                            return@addListener
                        }
                        val sharedViewPort = previewView.viewPort ?: run {
                            cameraError = true
                            return@addListener
                        }
                        val rotation = previewView.display.rotation
                        val preview = Preview.Builder().setTargetRotation(rotation).build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val ic = ImageCapture.Builder()
                            .setTargetRotation(rotation)
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                            .setJpegQuality(100)
                            .build()

                        val analysis = ImageAnalysis.Builder()
                            .setTargetRotation(rotation)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()

                        val mainExecutor = ContextCompat.getMainExecutor(ctx)
                        var lastAnalyzedAt = 0L  // Only accessed by the single analysis executor.
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            try {
                                if (scanUnderReview.get() || !active.get()) return@setAnalyzer
                                val plane = imageProxy.planes.firstOrNull() ?: return@setAnalyzer
                                val rotation = imageProxy.imageInfo.rotationDegrees
                                val crop = imageProxy.cropRect
                                val yBuffer = plane.buffer.duplicate()
                                val origin = yBuffer.position() + crop.top * plane.rowStride + crop.left * plane.pixelStride
                                if (origin !in yBuffer.position() until yBuffer.limit()) return@setAnalyzer
                                yBuffer.position(origin)
                                val whenMs = android.os.SystemClock.elapsedRealtime()
                                if (whenMs - lastAnalyzedAt < 60) return@setAnalyzer
                                lastAnalyzedAt = whenMs
                                val observation = analyzeFrameForDocument(
                                    yBuffer, crop.width(), crop.height(),
                                    plane.rowStride, plane.pixelStride, rotation
                                )
                                mainExecutor.execute {
                                    if (active.get() && generation == cameraGeneration && !scanUnderReview.get()) {
                                        onAnalysisFrame(observation, whenMs)
                                    }
                                }
                            } catch (_: Exception) {
                                mainExecutor.execute {
                                    if (active.get() && generation == cameraGeneration && !scanUnderReview.get()) {
                                        onAnalysisFrame(null, android.os.SystemClock.elapsedRealtime())
                                    }
                                }
                            } finally {
                                imageProxy.close()
                            }
                        }

                        try {
                            val camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                UseCaseGroup.Builder().setViewPort(sharedViewPort)
                                    .addUseCase(preview).addUseCase(ic).addUseCase(analysis).build()
                            )
                            cameraControl = camera.cameraControl
                            hasTorch = camera.cameraInfo.hasFlashUnit()
                            imageCapture = ic
                            unbindCamera[0] = { provider.unbind(preview, ic, analysis) }
                        } catch (_: Exception) {
                            cameraError = true
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    }
                    previewView
                },
                modifier = Modifier.fillMaxSize()
            ) }

            if (detectedQuad.isDetected && !isCapturingNow) {
                val corners = detectedQuad.points()
                val color = if (isDocStable) Color(0xFF93E3B6) else brandAccent
                Canvas(Modifier.fillMaxSize()) {
                    val pixels = corners.map { Offset(it.x * size.width, it.y * size.height) }
                    val maxLength = 24.dp.toPx()
                    val stroke = 2.75.dp.toPx()
                    pixels.forEachIndexed { i, corner ->
                        listOf(pixels[(i + 3) % 4], pixels[(i + 1) % 4]).forEach { neighbor ->
                            val vector = neighbor - corner
                            val length = vector.getDistance()
                            if (length > 0.01f) {
                                val end = corner + vector * (minOf(maxLength, length * 0.25f) / length)
                                drawLine(Color.Black.copy(alpha = 0.82f), corner, end, stroke + 2.dp.toPx(), StrokeCap.Round)
                                drawLine(color, corner, end, stroke, StrokeCap.Round)
                            }
                        }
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
            scanGate.retake(android.os.SystemClock.elapsedRealtime())
        }
        ScanPageReview(
            uri = candidate.uri,
            shutterCorners = candidate.shutterCorners,
            startWithPreview = true,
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
