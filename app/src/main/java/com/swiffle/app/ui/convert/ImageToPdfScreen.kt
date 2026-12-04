package com.swiffle.app.ui.convert

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.print.PrintManager
import android.app.Activity
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import java.util.concurrent.Executors
import com.swiffle.app.conversion.ImageToPdfConverter
import com.swiffle.app.theme.*
import com.swiffle.app.ui.components.DarkVoidAmbientLightPulse
import com.swiffle.app.ui.components.StockMaterialLogoShimmer
import com.swiffle.app.ui.components.SwiffleAnim
import com.swiffle.app.ui.components.SwiffleLottieOneShot
import com.swiffle.app.ui.components.SwiffleBrandedLoadingIndicator
import com.swiffle.app.ui.home.HomeThemeTokens
import com.swiffle.app.ui.home.rememberHomeTokens
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

// ── Windows 11 Fluent Motion & Physics Constants ──────────────────────────────
private const val FluentFasterDuration = 83
private const val FluentFastDuration = 167
private const val FluentNormalDuration = 250
private val FluentDecelerate = CubicBezierEasing(0.0f, 0.0f, 0.0f, 1.0f)
private val FluentAccelerate = CubicBezierEasing(1.0f, 0.0f, 1.0f, 1.0f)

// ── Windows 11 Fluent Colors & Brand Tints ────────────────────────────────────
private val FluentPptOrange    = Color(0xFFD83B01) // Microsoft PowerPoint
private val FluentExcelGreen   = Color(0xFF107C41) // Microsoft Excel / ID Card
private val FluentCompressAmber= Color(0xFFCA5010) // Compression

// ── Active Navigation Screen inside Convert & Scan Hub ────────────────────────
private enum class HubScreen {
    TOOLS_HUB,
    IMAGE_TO_PDF,
    REVIEW_CONVERT,
    SMART_SCAN_DOCS,
    SMART_SCAN_ID_CARD,
    EXCEL_STUDIO,
    PDF_TO_MARKDOWN,
    EXCEL_TO_MARKDOWN
}

data class ToolItem(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val badgeColor: Color,
    val badgeText: String? = null
)

/**
 * Windows 11 Fluent Design System Master Screen for Convert and Scan.
 * Incorporates physics-based, authentic Windows 11 Fluent transitions:
 * - Forward Navigation: Horizontal Slide In (0.35x) + Fade In (250ms Decelerate)
 * - Backward Pop: Scale In (0.94x) + Fade In paired with Horizontal Slide Out (250ms Accelerate)
 * - Camera Scanner Reveal: Bottom-Up Vertical Slide (0.30x) + Scale In (0.92x -> 1.0x) + Fade
 * - Modal Sheets: Bottom Slide In / Out with Backdrop Blur
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageToPdfScreen(
    onBack: () -> Unit,
    onOpenPdf: (Uri, String) -> Unit = { _, _ -> },
    vm: ConversionViewModel = viewModel(key = "image-to-pdf-draft")
) {
    val context = LocalContext.current
    val haptic  = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val isDark  = com.swiffle.app.theme.ThemeManager.isDarkThemeActive()
    val tokens  = rememberHomeTokens(isDark = isDark)

    val draftStatus by vm.scanDraftStatus.collectAsState()
    LaunchedEffect(vm, context) { vm.initializeScanDraft(context) }
    LaunchedEffect(draftStatus.message) {
        draftStatus.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.dismissScanDraftMessage()
        }
    }

    // Screen navigation state
    var currentScreen by rememberSaveable { mutableStateOf(HubScreen.TOOLS_HUB) }

    // ── Unified Swiffle Obsidian / Light Ivory Surface Tokens ────────────────
    val cardLayerFill  = tokens.cardTop
    val specularStroke = tokens.borderSubtle
    val textPrimary    = tokens.textPrimary
    val textSecondary  = tokens.textSecondary
    val textTertiary   = tokens.textMuted

    // Sub-tool dialog states
    var compressTargetUri by remember { mutableStateOf<Uri?>(null) }
    var showCompressModal by remember { mutableStateOf(false) }
    var selectedCompressLevel by remember { mutableStateOf(CompressionLevel.MEDIUM) }
    var isCompressing by remember { mutableStateOf(false) }
    var compressProgress by remember { mutableIntStateOf(0) }
    var compressionResult by remember { mutableStateOf<CompressionResult?>(null) }

    var isMerging by remember { mutableStateOf(false) }
    var mergeProgress by remember { mutableIntStateOf(0) }
    var mergeResult by remember { mutableStateOf<MergeResult?>(null) }

    var isConvertingPdfToJpg by remember { mutableStateOf(false) }
    var pdfToJpgProgress by remember { mutableIntStateOf(0) }
    var pdfToJpgResult by remember { mutableStateOf<PdfToJpgResult?>(null) }

    // File pickers
    val singlePdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            compressTargetUri = uri
            showCompressModal = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val multiPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            isMerging = true
            mergeProgress = 0
            coroutineScope.launch {
                val res = PdfToolsEngine.mergePdfs(context, uris) { prog -> mergeProgress = prog }
                isMerging = false
                res.fold(
                    onSuccess = { mergeResult = it },
                    onFailure = { Toast.makeText(context, it.message ?: "Merge failed", Toast.LENGTH_SHORT).show() }
                )
            }
        }
    }

    val pdfToJpgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            isConvertingPdfToJpg = true
            pdfToJpgProgress = 0
            coroutineScope.launch {
                val res = PdfToolsEngine.pdfToJpg(context, uri) { prog -> pdfToJpgProgress = prog }
                isConvertingPdfToJpg = false
                res.fold(
                    onSuccess = { pdfToJpgResult = it },
                    onFailure = { Toast.makeText(context, it.message ?: "Extraction failed", Toast.LENGTH_SHORT).show() }
                )
            }
        }
    }

    val importPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment ?: "Document.pdf"
            onOpenPdf(uri, name)
        }
    }

    val printPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val printIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/pdf")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(printIntent)
            } catch (_: Exception) {
                Toast.makeText(context, "No PDF print viewer installed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val officeFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            Toast.makeText(context, "Opening document in Swiffle Viewer...", Toast.LENGTH_SHORT).show()
            val name = uri.lastPathSegment ?: "document"
            onOpenPdf(uri, name)
        }
    }

    var scannerSourceScreen by rememberSaveable { mutableStateOf(HubScreen.TOOLS_HUB) }
    var retakePageId by rememberSaveable { mutableStateOf<Long?>(null) }
    var cameraPermissionDenied by rememberSaveable { mutableStateOf(false) }

    // Keep the result launcher above animated destinations. A picker result must still be
    // received after leaving the camera or after the operating system recreates the activity.
    val chooseScanPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) {
            vm.addImages(uris)
            currentScreen = HubScreen.REVIEW_CONVERT
        }
    }
    fun pickScanPhotos() {
        try {
            chooseScanPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "No photo picker is available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    // Camera permission for Smart Scan
    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            currentScreen = HubScreen.SMART_SCAN_DOCS
        } else {
            retakePageId = null
            cameraPermissionDenied = true
        }
    }

    fun startDocumentScan(source: HubScreen, replacePage: Long? = null) {
        scannerSourceScreen = source
        retakePageId = replacePage
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            currentScreen = HubScreen.SMART_SCAN_DOCS
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Camera permission for ID Card
    val idCardPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            currentScreen = HubScreen.SMART_SCAN_ID_CARD
        } else {
            Toast.makeText(context, "Camera permission required for ID card scanning", Toast.LENGTH_SHORT).show()
        }
    }

    // Handle Android system back gesture smoothly across all screens
    BackHandler(enabled = true) {
        when (currentScreen) {
            HubScreen.REVIEW_CONVERT -> currentScreen = HubScreen.IMAGE_TO_PDF
            HubScreen.IMAGE_TO_PDF, HubScreen.EXCEL_STUDIO, HubScreen.PDF_TO_MARKDOWN, HubScreen.EXCEL_TO_MARKDOWN -> currentScreen = HubScreen.TOOLS_HUB
            HubScreen.SMART_SCAN_DOCS, HubScreen.SMART_SCAN_ID_CARD -> {
                retakePageId = null
                currentScreen = if (vm.hasScanPagesOrPending) {
                    HubScreen.REVIEW_CONVERT
                } else scannerSourceScreen
            }
            HubScreen.TOOLS_HUB -> onBack()
        }
    }

    // ── Animated Screen Router (Fade & Horizontal Slide In / Out) ──
    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            if (targetState == HubScreen.SMART_SCAN_DOCS || targetState == HubScreen.SMART_SCAN_ID_CARD) {
                // Bottom-Up Camera Scanner Reveal
                (slideInVertically(
                    initialOffsetY = { fullHeight -> fullHeight },
                    animationSpec = tween(FluentNormalDuration, easing = FluentDecelerate)
                ) + fadeIn(
                    animationSpec = tween(FluentNormalDuration, easing = FluentDecelerate)
                )).togetherWith(
                    fadeOut(animationSpec = tween(FluentFastDuration, easing = FluentAccelerate))
                )
            } else if (initialState == HubScreen.SMART_SCAN_DOCS || initialState == HubScreen.SMART_SCAN_ID_CARD) {
                // Camera Scanner Dismissal
                fadeIn(animationSpec = tween(FluentNormalDuration, easing = FluentDecelerate)).togetherWith(
                    slideOutVertically(
                        targetOffsetY = { fullHeight -> fullHeight },
                        animationSpec = tween(FluentNormalDuration, easing = FluentAccelerate)
                    ) + fadeOut(animationSpec = tween(FluentFastDuration, easing = FluentAccelerate))
                )
            } else if (
                (initialState == HubScreen.REVIEW_CONVERT && (targetState == HubScreen.IMAGE_TO_PDF || targetState == HubScreen.TOOLS_HUB)) ||
                ((initialState == HubScreen.IMAGE_TO_PDF || initialState == HubScreen.EXCEL_STUDIO || initialState == HubScreen.PDF_TO_MARKDOWN || initialState == HubScreen.EXCEL_TO_MARKDOWN) && targetState == HubScreen.TOOLS_HUB)
            ) {
                // Horizontal Pop (Backward Return)
                com.swiffle.app.theme.SwiffleMotion.horizontalBackward()
            } else {
                // Horizontal Push (Forward Transition across all pages)
                com.swiffle.app.theme.SwiffleMotion.horizontalForward()
            }
        },
        label = "fluentScreenTransition",
        modifier = Modifier.fillMaxSize()
    ) { screen ->
        when (screen) {
            HubScreen.TOOLS_HUB -> {
                FluentToolsHubContent(
                    onBack = onBack,
                    onNavigateToImageToPdf = { currentScreen = HubScreen.IMAGE_TO_PDF },
                    onNavigateToExcel = { currentScreen = HubScreen.EXCEL_STUDIO },
                    onNavigateToPdfToMarkdown = { currentScreen = HubScreen.PDF_TO_MARKDOWN },
                    onNavigateToExcelToMarkdown = { currentScreen = HubScreen.EXCEL_TO_MARKDOWN },
                    onStartSmartScan = { startDocumentScan(HubScreen.TOOLS_HUB) },
                    onStartIdCardScan = {
                        scannerSourceScreen = HubScreen.TOOLS_HUB
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            currentScreen = HubScreen.SMART_SCAN_ID_CARD
                        } else {
                            idCardPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onPickSinglePdf = { singlePdfPicker.launch("application/pdf") },
                    onPickMultiPdf = { multiPdfPicker.launch("application/pdf") },
                    onPickPdfForJpg = { pdfToJpgPicker.launch("application/pdf") },
                    onPickPdfToImport = { importPdfPicker.launch("application/pdf") },
                    onPickPdfToPrint = { printPdfPicker.launch("application/pdf") },
                    onPickOfficeFile = { officeFilePicker.launch("*/*") },
                    tokens = tokens,
                    haptic = haptic,
                    context = context
                )
            }

            HubScreen.IMAGE_TO_PDF -> {
                FluentImageToPdfStudioLanding(
                    onBack = { currentScreen = HubScreen.TOOLS_HUB },
                    onOpenPdf = onOpenPdf,
                    onStartCameraScan = { startDocumentScan(HubScreen.IMAGE_TO_PDF) },
                    onChoosePhotos = ::pickScanPhotos,
                    onNavigateToReview = {
                        currentScreen = HubScreen.REVIEW_CONVERT
                    },
                    vm = vm
                )
            }

            HubScreen.REVIEW_CONVERT -> {
                FluentReviewAndConvertSubScreen(
                    onBack = { currentScreen = HubScreen.IMAGE_TO_PDF },
                    onOpenPdf = onOpenPdf,
                    onAddMoreFromCamera = { startDocumentScan(HubScreen.REVIEW_CONVERT) },
                    onChoosePhotos = ::pickScanPhotos,
                    onRetakePage = { id -> startDocumentScan(HubScreen.REVIEW_CONVERT, id) },
                    onFinishedConversion = {
                        currentScreen = HubScreen.IMAGE_TO_PDF
                    },
                    vm = vm
                )
            }

            HubScreen.SMART_SCAN_DOCS -> {
                val replacementId = remember { retakePageId }
                FluentCameraScannerSheet(
                    initialMode = ScannerMode.DOCS,
                    replaceSinglePage = replacementId != null,
                    onCapture = { uri ->
                        if (replacementId == null) vm.addImage(uri) else vm.replaceImage(replacementId, uri)
                    },
                    onChoosePhotos = if (replacementId != null) null else {
                        {
                            currentScreen = if (vm.hasScanPagesOrPending) HubScreen.REVIEW_CONVERT else HubScreen.IMAGE_TO_PDF
                            pickScanPhotos()
                        }
                    },
                    onClose = {
                        retakePageId = null
                        currentScreen = if (vm.hasScanPagesOrPending) HubScreen.REVIEW_CONVERT else scannerSourceScreen
                    }
                )
            }

            HubScreen.SMART_SCAN_ID_CARD -> {
                FluentCameraScannerSheet(
                    initialMode = ScannerMode.ID_CARD,
                    onCapture = { uri ->
                        vm.addImage(uri)
                    },
                    onClose = {
                        currentScreen = if (vm.hasScanPagesOrPending) HubScreen.REVIEW_CONVERT else scannerSourceScreen
                    }
                )
            }

            HubScreen.EXCEL_STUDIO -> {
                ImageToExcelScreen(
                    onBack = { currentScreen = HubScreen.TOOLS_HUB }
                )
            }

            HubScreen.EXCEL_TO_MARKDOWN -> {
                ExcelToMarkdownScreen(onBack = { currentScreen = HubScreen.TOOLS_HUB })
            }

            HubScreen.PDF_TO_MARKDOWN -> {
                PdfToMarkdownScreen(
                    onBack = { currentScreen = HubScreen.TOOLS_HUB }
                )
            }
        }
    }

    if (cameraPermissionDenied) {
        AlertDialog(
            onDismissRequest = { cameraPermissionDenied = false },
            title = { Text("Camera access is off") },
            text = { Text("Enable Camera in Android’s app settings to scan, or choose existing images without camera access.") },
            confirmButton = {
                TextButton(onClick = { cameraPermissionDenied = false; pickScanPhotos() }) { Text("Choose images") }
            },
            dismissButton = { TextButton(onClick = { cameraPermissionDenied = false }) { Text("Cancel") } },
            containerColor = tokens.cardTop
        )
    }

    // ── Animated Dialog: Compress PDF Modal Sheet (Obsidian Glass) ────────────
    if (showCompressModal && compressTargetUri != null) {
        Dialog(
            onDismissRequest = { if (!isCompressing) showCompressModal = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .clip(sheetShape)
                        .background(Brush.verticalGradient(listOf(tokens.surfaceElevatedTop, tokens.surfaceElevatedBottom)))
                        .border(0.9.dp, tokens.borderStrong, sheetShape)
                        .navigationBarsPadding()
                        .padding(22.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Compress PDF",
                            color = tokens.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp,
                            fontFamily = ClaudeSerif
                        )
                        IconButton(
                            onClick = { showCompressModal = false },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, "Close", tint = tokens.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    CompressionLevel.values().forEach { level ->
                        val isSelected = level == selectedCompressLevel
                        val itemShape = RoundedCornerShape(16.dp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(itemShape)
                                .background(
                                    if (isSelected) tokens.accentRose.copy(alpha = if (isDark) 0.16f else 0.09f)
                                    else tokens.cardBottom
                                )
                                .border(
                                    width = if (isSelected) 1.1.dp else 0.8.dp,
                                    color = if (isSelected) tokens.accentRose else tokens.borderSubtle,
                                    shape = itemShape
                                )
                                .clickable { selectedCompressLevel = level }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    level.title,
                                    color = tokens.textPrimary,
                                    fontFamily = ClaudeSerif,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.5.sp
                                )
                                Text(
                                    level.subtitle,
                                    color = tokens.textSecondary,
                                    fontFamily = ClaudeSans,
                                    fontSize = 12.sp
                                )
                            }
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedCompressLevel = level },
                                colors = RadioButtonDefaults.colors(selectedColor = tokens.accentRose)
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    Button(
                        onClick = {
                            isCompressing = true
                            compressProgress = 0
                            coroutineScope.launch {
                                val res = PdfToolsEngine.compressPdf(
                                    context = context,
                                    pdfUri = compressTargetUri!!,
                                    level = selectedCompressLevel
                                ) { prog -> compressProgress = prog }
                                isCompressing = false
                                showCompressModal = false
                                res.fold(
                                    onSuccess = { compressionResult = it },
                                    onFailure = { Toast.makeText(context, it.message ?: "Compression failed", Toast.LENGTH_SHORT).show() }
                                )
                            }
                        },
                        enabled = !isCompressing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB12450))
                    ) {
                        if (isCompressing) {
                            Text("Compressing $compressProgress%…", color = Color.White, fontFamily = ClaudeSans, fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("Compress PDF", color = Color.White, fontFamily = ClaudeSans, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                        }
                    }
                }
            }
        }
    }

    // ── Animated Dialog: Compression Success Modal (Obsidian Glass) ───────────
    if (compressionResult != null) {
        val r = compressionResult!!
        Dialog(
            onDismissRequest = { compressionResult = null },
            properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
        ) {
            val dialogShape = RoundedCornerShape(24.dp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(dialogShape)
                    .background(Brush.verticalGradient(listOf(tokens.surfaceElevatedTop, tokens.surfaceElevatedBottom)))
                    .border(0.9.dp, tokens.borderStrong, dialogShape)
                    .padding(24.dp)
            ) {
                SwiffleLottieOneShot(SwiffleAnim.SUCCESS_CHECK, size = 80.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Compressed successfully!",
                    color = tokens.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                    fontFamily = ClaudeSerif
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${PdfToolsEngine.formatBytes(r.originalSizeBytes)} → ${PdfToolsEngine.formatBytes(r.compressedSizeBytes)} (${r.reductionPercent}% reduced)",
                    color = tokens.accentRose,
                    fontFamily = ClaudeSans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.cardBottom)
                        .border(0.8.dp, tokens.borderSubtle, RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Icon(FluentIcons.Compress, null, tint = tokens.accentRose, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(r.outputFile.name, color = tokens.textPrimary, fontFamily = ClaudeSans, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Saved in Documents/Swiffle", color = tokens.textMuted, fontFamily = ClaudeSans, fontSize = 11.sp)
                    }
                }

                Spacer(Modifier.height(18.dp))

                Button(
                    onClick = {
                        val target = r.contentUri
                        val name = r.outputFile.name
                        compressionResult = null
                        onOpenPdf(target, name)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB12450))
                ) {
                    Text("Open PDF", color = Color.White, fontFamily = ClaudeSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }

    // ── Animated Dialog: Merge Success Modal (Obsidian Glass) ─────────────────
    if (mergeResult != null) {
        val r = mergeResult!!
        Dialog(onDismissRequest = { mergeResult = null }) {
            val dialogShape = RoundedCornerShape(24.dp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(dialogShape)
                    .background(Brush.verticalGradient(listOf(tokens.surfaceElevatedTop, tokens.surfaceElevatedBottom)))
                    .border(0.9.dp, tokens.borderStrong, dialogShape)
                    .padding(24.dp)
            ) {
                SwiffleLottieOneShot(SwiffleAnim.SUCCESS_CHECK, size = 80.dp)
                Spacer(Modifier.height(8.dp))
                Text("PDFs Merged Successfully!", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, fontFamily = ClaudeSerif)
                Spacer(Modifier.height(4.dp))
                Text("Combined into ${r.totalPages} pages (${PdfToolsEngine.formatBytes(r.fileSizeBytes)})", color = tokens.textSecondary, fontFamily = ClaudeSans, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = {
                        val uri = r.contentUri
                        val name = r.outputFile.name
                        mergeResult = null
                        onOpenPdf(uri, name)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB12450))
                ) {
                    Text("Open PDF", color = Color.White, fontFamily = ClaudeSans, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // ── Animated Dialog: PDF to JPG Success Modal (Obsidian Glass) ────────────
    if (pdfToJpgResult != null) {
        val r = pdfToJpgResult!!
        Dialog(onDismissRequest = { pdfToJpgResult = null }) {
            val dialogShape = RoundedCornerShape(24.dp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(dialogShape)
                    .background(Brush.verticalGradient(listOf(tokens.surfaceElevatedTop, tokens.surfaceElevatedBottom)))
                    .border(0.9.dp, tokens.borderStrong, dialogShape)
                    .padding(24.dp)
            ) {
                SwiffleLottieOneShot(SwiffleAnim.SUCCESS_CHECK, size = 80.dp)
                Spacer(Modifier.height(8.dp))
                Text("Images Extracted!", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, fontFamily = ClaudeSerif)
                Spacer(Modifier.height(4.dp))
                Text("${r.pageCount} pages saved as high-res JPG in Gallery", color = tokens.textSecondary, fontFamily = ClaudeSans, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { pdfToJpgResult = null },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB12450))
                ) {
                    Text("Done", color = Color.White, fontFamily = ClaudeSans, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun FluentSubtleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    tint: Color,
    surface: Color,
    stroke: Color
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = surface,
        border = BorderStroke(1.dp, stroke),
        modifier = Modifier
            .size(36.dp)
            .clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(17.dp))
        }
    }
}

// ── Sub-Screen 1: Fluent Image to PDF Studio Landing ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FluentImageToPdfStudioLanding(
    onBack: () -> Unit,
    onOpenPdf: (Uri, String) -> Unit,
    onStartCameraScan: () -> Unit,
    onChoosePhotos: () -> Unit,
    onNavigateToReview: () -> Unit,
    vm: ConversionViewModel
) {
    val context = LocalContext.current
    val images by vm.images.collectAsState()
    val draft by vm.scanDraftStatus.collectAsState()
    val recentConversions by vm.recentConversions.collectAsState()
    val brand = LocalSwiffleColors.current
    LaunchedEffect(Unit) { vm.loadRecentConversions(context) }

    Scaffold(
        containerColor = brand.bgPage,
        topBar = { ImagePdfTopBar("Image to PDF", onBack) }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Make a PDF from images", style = MaterialTheme.typography.headlineSmall,
                        fontFamily = ClaudeSerif, color = brand.textPrimary)
                    Text("Choose photos or scan with your camera. Each image becomes a page.",
                        style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary)
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = brand.surfaceContainerLow,
                    border = BorderStroke(1.dp, brand.borderDefault),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onStartCameraScan,
                            enabled = !draft.isRestoring,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("image_pdf_camera"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Maroon700, contentColor = Color.White)
                        ) {
                            Icon(FluentIcons.CameraScan, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Scan with camera")
                        }
                        OutlinedButton(
                            onClick = onChoosePhotos,
                            enabled = !draft.isRestoring,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("image_pdf_choose"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, brand.borderDefault),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = brand.textPrimary)
                        ) {
                            Icon(FluentIcons.PhotoGallery, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Choose images")
                        }
                    }
                }
                when {
                    draft.isRestoring -> Text("Restoring your scan draft…", style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary)
                    draft.pendingOperations > 0 -> Text("Saving your scan draft…", style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary)
                }
                if (images.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onNavigateToReview,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = brand.textPrimary)
                    ) { Text("Resume draft · " + imagePdfPageCount(images.size)) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recent PDFs", style = MaterialTheme.typography.titleMedium,
                        fontFamily = ClaudeSans, color = brand.textPrimary)
                    if (recentConversions.isEmpty()) {
                        Text("PDFs you create will appear here.",
                            style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary)
                    } else {
                        recentConversions.forEach { item ->
                            Surface(
                                onClick = { onOpenPdf(item.uri, item.name) },
                                shape = RoundedCornerShape(12.dp),
                                color = brand.bgSurface,
                                border = BorderStroke(1.dp, brand.borderDefault),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(FluentIcons.DocumentPdf, null, tint = brand.primaryAccent,
                                        modifier = Modifier.size(22.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium, color = brand.textPrimary,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.formattedDate + " · " + item.formattedSize,
                                            style = MaterialTheme.typography.bodySmall, color = brand.textSecondary)
                                    }
                                    Icon(Icons.Filled.ChevronRight, null, tint = brand.textSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun imagePdfPageCount(count: Int): String = if (count == 1) "1 page" else "$count pages"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImagePdfTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val brand = LocalSwiffleColors.current
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge,
            fontFamily = ClaudeSans, color = brand.textPrimary, maxLines = 1,
            overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = brand.textPrimary)
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = brand.bgPage)
    )
}

// ── Sub-Screen 2: Dedicated Review & Convert Workspace (User Proposed Architecture!) ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FluentReviewAndConvertSubScreen(
    onBack: () -> Unit,
    onOpenPdf: (Uri, String) -> Unit,
    onAddMoreFromCamera: () -> Unit,
    onChoosePhotos: () -> Unit,
    onRetakePage: (Long) -> Unit,
    onFinishedConversion: () -> Unit,
    vm: ConversionViewModel
) {
    val brand = LocalSwiffleColors.current
    val context = LocalContext.current
    val haptic  = LocalHapticFeedback.current

    val images by vm.images.collectAsState()
    val draft by vm.scanDraftStatus.collectAsState()
    val state  by vm.conversionState.collectAsState()

    var config by remember { mutableStateOf(ImagePdfConfig()) }
    var showClearPages by remember { mutableStateOf(false) }
    var showConfigSheet by remember { mutableStateOf(false) }
    var inspectingItem by remember { mutableStateOf<ImageItem?>(null) }
    var cropTargetItem by remember { mutableStateOf<ImageItem?>(null) }

    // Fullscreen Page Inspector (Bug 5: Full width & height with Rotate 90°, Crop, Delete)
    if (inspectingItem != null) {
        val currItem = inspectingItem!!
        val currIndex = images.indexOfFirst { it.id == currItem.id }
        if (currIndex != -1) {
            PageInspectorDialog(
                item = images[currIndex],
                pageIndex = currIndex,
                totalPages = images.size,
                onDismiss = { inspectingItem = null },
                onRotate = {
                    vm.rotateImage(currItem.id)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onCrop = {
                    cropTargetItem = currItem
                    inspectingItem = null
                },
                onRetake = {
                    inspectingItem = null
                    onRetakePage(currItem.id)
                },
                onDelete = {
                    vm.removeImage(currItem.id)
                    inspectingItem = null
                }
            )
        } else {
            inspectingItem = null
        }
    }

    // Document Crop Dialog
    if (cropTargetItem != null) {
        DocumentCropDialog(
            imageUri = cropTargetItem!!.uri,
            onDismiss = { cropTargetItem = null },
            onCropSaved = { newUri ->
                vm.replaceImage(cropTargetItem!!.id, newUri)
                cropTargetItem = null
            }
        )
    }

    if (showConfigSheet) {
        ModalBottomSheet(
            onDismissRequest = { showConfigSheet = false },
            containerColor = brand.bgSurface,
            contentColor = brand.textPrimary
        ) {
            PreFlightConfigSheetContent(
                config = config,
                onChange = { config = it },
                onDismiss = { showConfigSheet = false },
                onConfirm = { name, isLossless, isAiOcr, password ->
                    showConfigSheet = false
                    vm.convertImagesToPdf(context, name, isLossless, password, isAiOcr)
                }
            )
        }
    }

    // Fullscreen Backdrop Blur Loading Experience
    if (state is ConversionState.Converting) {
        val c = state as ConversionState.Converting
        ConversionBackdropLoader(
            message = c.progress
        )
    }

    if (state is ConversionState.Success) {
        val s = state as ConversionState.Success
        fun completeFlow() {
            vm.clearImages()
            vm.resetState()
            onFinishedConversion()
        }

        CompletedPdfActionsDialog(
            contentUri = s.contentUri,
            file = s.outputFile,
            formattedSize = s.formattedSize,
            pageCount = images.size,
            onOpenPdf = { uri, name ->
                completeFlow()
                onOpenPdf(uri, name)
            },
            onAskPdf = { uri, _ ->
                val askIntent = Intent(context, com.swiffle.app.ui.canvas.PdfViewerActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/pdf")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putExtra("swiffle.openAsk", true)
                try {
                    context.startActivity(askIntent)
                    completeFlow()
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, "Couldn’t open Ask Swiffle for this PDF.", Toast.LENGTH_SHORT).show()
                }
            },
            onRenamed = { change -> vm.onCompletedPdfRenamed(context, change) },
            onDone = ::completeFlow
        )
    }
    val conversionError = state as? ConversionState.Error
    if (conversionError != null) {
        AlertDialog(
            onDismissRequest = vm::resetState,
            title = { Text("Couldn’t create the PDF") },
            text = { Text(conversionError.message) },
            confirmButton = { TextButton(onClick = vm::resetState) { Text("OK") } },
            containerColor = brand.bgSurface
        )
    }

    Scaffold(
        containerColor = brand.bgPage,
        topBar = {
            ImagePdfTopBar("Review pages", onBack) {
                if (images.isNotEmpty()) {
                    IconButton(onClick = { showClearPages = true }) {
                        Icon(FluentIcons.Delete, "Clear pages", tint = brand.textSecondary)
                    }
                }
            }
        },
        bottomBar = {
            if (images.isNotEmpty()) {
                Surface(color = brand.bgSurface, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        HorizontalDivider(color = brand.borderDefault)
                        Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                            Button(
                                onClick = { showConfigSheet = true },
                                enabled = state !is ConversionState.Converting && !draft.isRestoring && draft.pendingOperations == 0,
                                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                                    .heightIn(min = 48.dp).testTag("image_pdf_configure"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Maroon700, contentColor = Color.White)
                            ) { Text("Save as PDF") }
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (images.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(20.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(FluentIcons.DocumentPdf, null, tint = brand.textSecondary, modifier = Modifier.size(32.dp))
                    Text(
                        if (draft.isRestoring || draft.pendingOperations > 0) "Preparing your scan draft…" else "No pages to review",
                        style = MaterialTheme.typography.titleMedium, color = brand.textPrimary
                    )
                    if (!draft.isRestoring && draft.pendingOperations == 0) {
                        ScanReviewSources(onAddMoreFromCamera, onChoosePhotos)
                    }
                    TextButton(onClick = onBack) { Text("Back to Image to PDF") }
                }
            }
        } else {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(imagePdfPageCount(images.size), style = MaterialTheme.typography.titleMedium,
                            color = brand.textPrimary)
                        Text("Tap a page to inspect it. Touch and hold to reorder.",
                            style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary)
                        ScanReviewSources(onAddMoreFromCamera, onChoosePhotos)
                    }
                    FluidReorderableGrid(
                        images = images,
                        onReorder = { from, to -> vm.reorderImages(from, to) },
                        onInspect = { item -> inspectingItem = item },
                        cardFill = brand.surfaceContainerLow,
                        stroke = brand.borderDefault,
                        textPrimary = brand.textPrimary,
                        haptic = haptic,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
    if (showClearPages) {
        AlertDialog(
            onDismissRequest = { showClearPages = false },
            title = { Text("Clear these pages?") },
            text = { Text("This clears the selection, not the original images.") },
            dismissButton = { TextButton(onClick = { showClearPages = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    showClearPages = false
                    vm.clearImages()
                    onBack()
                }) { Text("Clear pages") }
            },
            containerColor = brand.bgSurface
        )
    }
}

@Composable
private fun ScanReviewSources(onCamera: () -> Unit, onPhotos: () -> Unit) {
    val brand = LocalSwiffleColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onCamera, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 6.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = brand.textPrimary)) {
            Icon(FluentIcons.CameraScan, null, Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp)); Text("Scan more", maxLines = 1)
        }
        OutlinedButton(onClick = onPhotos, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 6.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = brand.textPrimary)) {
            Icon(FluentIcons.PhotoGallery, null, Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp)); Text("Add images", maxLines = 1)
        }
    }
}

// ── Fluid Reorderable Grid Component (Bug 1 Fixed!) ────────────────────────────

@Composable
private fun FluidReorderableGrid(
    images: List<ImageItem>,
    onReorder: (Int, Int) -> Unit,
    onInspect: (ImageItem) -> Unit,
    cardFill: Color,
    stroke: Color,
    textPrimary: Color,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    modifier: Modifier = Modifier
) {
    val brandAccent = LocalSwiffleColors.current.primaryAccent
    val density = LocalDensity.current

    // 2-column A4 layout
    BoxWithConstraints(modifier = modifier) {
        val totalWidth = maxWidth
        val spacing = 12.dp
        val cols = 2
        val cardWidth = (totalWidth - spacing) / cols
        val cardHeight = cardWidth / 0.707f // A4 Aspect Ratio

        val cardWidthPx = with(density) { cardWidth.toPx() }
        val cardHeightPx = with(density) { cardHeight.toPx() }
        val spacingPx = with(density) { spacing.toPx() }

        val rowCount = (images.size + cols - 1) / cols
        val totalGridHeight = (cardHeight * rowCount) + (spacing * (rowCount - 1).coerceAtLeast(0)) + 80.dp

        var draggedItemId by remember { mutableStateOf<Long?>(null) }
        var draggedIndex by remember { mutableIntStateOf(-1) }
        var currentTargetIndex by remember { mutableIntStateOf(-1) }
        var dragOffset by remember { mutableStateOf(Offset.Zero) }
        val scrollState = rememberScrollState()

        // 60FPS Fluid Auto-Scroll when dragging near viewport boundaries!
        LaunchedEffect(draggedItemId) {
            if (draggedItemId != null && draggedIndex != -1) {
                while (true) {
                    val r = draggedIndex / cols
                    val origCardY = r * (cardHeightPx + spacingPx)
                    val currentTopInViewport = origCardY + dragOffset.y - scrollState.value
                    val currentBottomInViewport = currentTopInViewport + cardHeightPx
                    val viewportHeightPx = with(density) { maxHeight.toPx() }
                    val edgeThresholdPx = with(density) { 90.dp.toPx() }

                    if (currentTopInViewport < edgeThresholdPx && scrollState.value > 0) {
                        val factor = ((edgeThresholdPx - currentTopInViewport) / edgeThresholdPx).coerceIn(0.2f, 1.2f)
                        val step = (-18f * factor).toInt()
                        val newPos = (scrollState.value + step).coerceIn(0, scrollState.maxValue)
                        scrollState.scrollTo(newPos)
                    } else if (currentBottomInViewport > viewportHeightPx - edgeThresholdPx && scrollState.value < scrollState.maxValue) {
                        val factor = ((currentBottomInViewport - (viewportHeightPx - edgeThresholdPx)) / edgeThresholdPx).coerceIn(0.2f, 1.2f)
                        val step = (18f * factor).toInt()
                        val newPos = (scrollState.value + step).coerceIn(0, scrollState.maxValue)
                        scrollState.scrollTo(newPos)
                    }
                    kotlinx.coroutines.delay(16)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(totalGridHeight)
            ) {
                images.forEachIndexed { index, item ->
                    key(item.id) {
                        val liveIndex by rememberUpdatedState(index)
                        val isDragged = (draggedItemId == item.id)

                        // Dynamic live slot reordering: calculate prospective slot for all non-dragged items!
                        val effectiveSlot = when {
                            draggedIndex == -1 || currentTargetIndex == -1 -> liveIndex
                            liveIndex == draggedIndex -> liveIndex
                            draggedIndex < currentTargetIndex && liveIndex > draggedIndex && liveIndex <= currentTargetIndex -> liveIndex - 1
                            draggedIndex > currentTargetIndex && liveIndex >= currentTargetIndex && liveIndex < draggedIndex -> liveIndex + 1
                            else -> liveIndex
                        }

                        val slotCol = effectiveSlot % cols
                        val slotRow = effectiveSlot / cols
                        val targetSlotX = slotCol * (cardWidthPx + spacingPx)
                        val targetSlotY = slotRow * (cardHeightPx + spacingPx)

                        val origCol = liveIndex % cols
                        val origRow = liveIndex / cols
                        val origX = origCol * (cardWidthPx + spacingPx)
                        val origY = origRow * (cardHeightPx + spacingPx)

                        // Spring animation for fluid tile movement (NoBouncy for precision tactile slide)
                        val animX by animateFloatAsState(
                            targetValue = if (isDragged) (origX + dragOffset.x) else targetSlotX,
                            animationSpec = if (isDragged) snap() else spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "cardX_${item.id}"
                        )
                        val animY by animateFloatAsState(
                            targetValue = if (isDragged) (origY + dragOffset.y) else targetSlotY,
                            animationSpec = if (isDragged) snap() else spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "cardY_${item.id}"
                        )

                    val cardElevation by animateDpAsState(
                        targetValue = if (isDragged) 24.dp else 2.dp,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                        label = "elev_${item.id}"
                    )
                    val cardScale by animateFloatAsState(
                        targetValue = if (isDragged) 1.07f else 1.0f,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                        label = "scale_${item.id}"
                    )

                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(animX.roundToInt(), animY.roundToInt())
                            }
                            .size(cardWidth, cardHeight)
                            .zIndex(if (isDragged) 100f else 1f)
                            .graphicsLayer {
                                scaleX = cardScale
                                scaleY = cardScale
                                shadowElevation = with(density) { cardElevation.toPx() }
                            }
                            .clip(RoundedCornerShape(10.dp))
                            .background(cardFill)
                            .border(
                                width = if (isDragged) 2.dp else 1.dp,
                                color = if (isDragged) brandAccent else stroke,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .pointerInput(item.id, liveIndex) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        draggedItemId = item.id
                                        draggedIndex = liveIndex
                                        currentTargetIndex = liveIndex
                                        dragOffset = Offset.Zero
                                    },
                                    onDragEnd = {
                                        val from = draggedIndex
                                        val to = currentTargetIndex
                                        if (from != -1 && to != -1 && from != to) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onReorder(from, to)
                                        }
                                        draggedItemId = null
                                        draggedIndex = -1
                                        currentTargetIndex = -1
                                        dragOffset = Offset.Zero
                                    },
                                    onDragCancel = {
                                        draggedItemId = null
                                        draggedIndex = -1
                                        currentTargetIndex = -1
                                        dragOffset = Offset.Zero
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffset += dragAmount

                                        val curCol = liveIndex % cols
                                        val curRow = liveIndex / cols
                                        val curOrigX = curCol * (cardWidthPx + spacingPx)
                                        val curOrigY = curRow * (cardHeightPx + spacingPx)

                                        val currentCenterX = curOrigX + dragOffset.x + cardWidthPx / 2f
                                        val currentCenterY = curOrigY + dragOffset.y + cardHeightPx / 2f

                                        val col = (currentCenterX / (cardWidthPx + spacingPx)).toInt().coerceIn(0, cols - 1)
                                        val row = (currentCenterY / (cardHeightPx + spacingPx)).toInt().coerceIn(0, rowCount - 1)
                                        val target = (row * cols + col).coerceIn(0, images.size - 1)

                                        if (target != currentTargetIndex) {
                                            currentTargetIndex = target
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                )
                            }
                    ) {
                        // Image Thumbnail (Tap to open full page inspector!)
                        AsyncImage(
                            model = item.uri,
                            contentDescription = "Page ${liveIndex + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = item.rotationDegrees }
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (draggedItemId == null) {
                                        onInspect(item)
                                    }
                                }
                                .semantics {
                                    customActions = buildList {
                                        if (liveIndex > 0) add(CustomAccessibilityAction("Move page earlier") {
                                            onReorder(liveIndex, liveIndex - 1); true
                                        })
                                        if (liveIndex < images.lastIndex) add(CustomAccessibilityAction("Move page later") {
                                            onReorder(liveIndex, liveIndex + 1); true
                                        })
                                    }
                                }
                        )

                        // Page Number Badge (P1, P2...) - Dynamically shows prospective slot!
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cardFill.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, stroke),
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        ) {
                            Text(
                                "P${effectiveSlot + 1}",
                                color = textPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = GoogleSans,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                    }
                    }
                }
            }
        }
    }
}

// ── Page Inspector & Editor Modal (Bug 5 Fixed: Full Width + Rotate, Crop, Delete!) ──

@Composable
private fun PageInspectorDialog(
    item: ImageItem,
    pageIndex: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onRotate: () -> Unit,
    onCrop: () -> Unit,
    onRetake: () -> Unit,
    onDelete: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.95f))
        ) {
            // Top Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.16f)
                ) {
                    Text(
                        "Page ${pageIndex + 1} of $totalPages",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GoogleSans,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(Modifier.width(48.dp))
            }

            // Image Preview in Center
            AsyncImage(
                model = item.uri,
                contentDescription = "Page preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 20.dp, end = 20.dp, top = 80.dp, bottom = 144.dp)
                    .graphicsLayer { rotationZ = item.rotationDegrees }
            )

            TextButton(onClick = onRetake,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(bottom = 87.dp).heightIn(min = 48.dp).testTag("scan_replace_page"),
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFFAEC7))) {
                Icon(FluentIcons.CameraScan, null, Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp)); Text("Retake this page")
            }

            // Bottom Action Bar: Rotate 90°, Crop, Delete
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color(0xFF202020).copy(alpha = 0.95f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                shadowElevation = 16.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
                    .navigationBarsPadding()
                    .height(60.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
                ) {
                    // Rotate
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRotate() }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(FluentIcons.RotateClockwise, "Rotate 90°", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Rotate 90°", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = GoogleSans)
                    }

                    Box(modifier = Modifier.width(1.dp).height(24.dp).background(Color.White.copy(alpha = 0.2f)))

                    // Crop
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCrop() }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(FluentIcons.Crop, "Crop", tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Crop", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = GoogleSans)
                    }

                    Box(modifier = Modifier.width(1.dp).height(24.dp).background(Color.White.copy(alpha = 0.2f)))

                    // Delete
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onDelete() }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(FluentIcons.Delete, "Delete", tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                        Text("Delete", color = Color(0xFFFF6B6B), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = GoogleSans)
                    }
                }
            }
        }
    }
}

// ── Pre-Flight Configuration Modal (Bug 3: Real Password Protection Support!) ──

private data class ImagePdfConfig(
    val fileName: String = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
        .format(java.util.Date()).let { "Swiffle_Doc_$it" },
    val isLossless: Boolean = true,
    val isAiOcr: Boolean = true,
    val hasPassword: Boolean = false,
    val password: String = ""
)

@Composable
private fun PreFlightConfigSheetContent(
    config: ImagePdfConfig,
    onChange: (ImagePdfConfig) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (name: String, isLossless: Boolean, isAiOcr: Boolean, password: String?) -> Unit
) {
    val brand = LocalSwiffleColors.current
    val name = config.fileName.trim()
    val baseName = name.replace(Regex("(?i)(?:\\.pdf)+$"), "").trim()
    val validName = baseName.isNotBlank() && baseName !in setOf(".", "..") &&
        baseName.none { it == '/' || it == '\\' || it.isISOControl() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                .imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("PDF settings", style = MaterialTheme.typography.titleLarge, fontFamily = ClaudeSerif,
                    modifier = Modifier.weight(1f), color = brand.textPrimary)
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close PDF settings", tint = brand.textPrimary) }
            }
            OutlinedTextField(
                value = config.fileName,
                onValueChange = { onChange(config.copy(fileName = it.take(120))) },
                label = { Text("File name") },
                suffix = { if (!name.endsWith(".pdf", ignoreCase = true)) Text(".pdf") },
                isError = name.isNotEmpty() && !validName,
                supportingText = {
                    if (name.isNotEmpty() && !validName) Text("Enter a name without slashes or control characters.")
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("image_pdf_file_name")
            )
            Column(Modifier.selectableGroup()) {
                Text("Image quality", style = MaterialTheme.typography.titleSmall, color = brand.textPrimary)
                ImagePdfQualityOption(
                    "High detail", "Keep the photo's proportions with less compression.", config.isLossless, { onChange(config.copy(isLossless = true)) }
                )
                ImagePdfQualityOption(
                    "Compact A4", "Smaller pages for sharing and printing.", !config.isLossless, { onChange(config.copy(isLossless = false)) }
                )
            }
            HorizontalDivider(color = brand.borderDefault)
            ImagePdfSwitch("Searchable text", "Recognize text so it can be selected and searched.", config.isAiOcr) {
                onChange(config.copy(isAiOcr = it))
            }
            ImagePdfSwitch("Password protection", "Require a password to open the PDF.", config.hasPassword) {
                onChange(config.copy(hasPassword = it, password = if (it) config.password else ""))
            }
            if (config.hasPassword) {
                OutlinedTextField(
                    value = config.password,
                    onValueChange = { onChange(config.copy(password = it)) },
                    label = { Text("PDF password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = { onConfirm(baseName, config.isLossless, config.isAiOcr, config.password.trim().takeIf { config.hasPassword }) },
                enabled = validName && (!config.hasPassword || config.password.isNotBlank()),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("image_pdf_create"),
                colors = ButtonDefaults.buttonColors(containerColor = Maroon700, contentColor = Color.White)
            ) { Text("Create PDF") }
        }
    }
}

@Composable
private fun ImagePdfQualityOption(title: String, subtitle: String, selected: Boolean, onSelect: () -> Unit) {
    val brand = LocalSwiffleColors.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RadioButton(selected, null, colors = RadioButtonDefaults.colors(selectedColor = brand.primaryAccent))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = brand.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = brand.textSecondary)
        }
    }
}

@Composable
private fun ImagePdfSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val brand = LocalSwiffleColors.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = brand.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = brand.textSecondary)
        }
        Switch(checked, null, colors = SwitchDefaults.colors(checkedTrackColor = Maroon700))
    }
}

// ── Backdrop Blur Loading Modal ───────────────────────────────────────────────

@Composable
private fun ConversionBackdropLoader(message: String) {
    val brand = LocalSwiffleColors.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Creating PDF", fontFamily = ClaudeSerif, color = brand.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SwiffleBrandedLoadingIndicator(size = 38.dp, label = "Creating PDF", tint = brand.primaryAccent)
                Text(message, style = MaterialTheme.typography.bodyMedium, color = brand.textSecondary)
            }
        },
        confirmButton = {},
        containerColor = brand.bgSurface,
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    )
}
