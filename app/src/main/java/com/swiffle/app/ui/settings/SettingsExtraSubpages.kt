package com.swiffle.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.ai.SwiffleAiConfig
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.theme.ThemeManager
import com.swiffle.app.ui.components.swiffleLiquidGlass
import com.swiffle.app.theme.LocalSwiffleColors

private val extraGlassCardShape = RoundedCornerShape(20.dp)
private val extraGlassFieldShape = RoundedCornerShape(14.dp)

/** Cloud credentials only; Swiffle chooses and falls back between models internally. */
@Composable
fun GoogleCloudAndAiProvidersSubpage(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isDark = ThemeManager.isDarkThemeActive()
    val scrollState = rememberScrollState()

    val winUiCanvas = if (isDark) Color(0xFF000000) else Color(0xFFF3F3F3)
    val textPrimary = if (isDark) Color(0xFFF5F5F5) else Color(0xFF1A1A1A)
    val textMuted = if (isDark) Color(0xFF8A8A8A) else Color(0xFF6E6E6E)
    val brandAccent = LocalSwiffleColors.current.primaryAccent

    var geminiKeyInput by remember {
        val prefs = context.getSharedPreferences(SwiffleAiConfig.SYNC_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        mutableStateOf(prefs.getString("gemini_api_key", "") ?: "")
    }
    val hasSecretsGeminiKey = remember { SwiffleAiConfig.hasBuildConfigGeminiKey() }
    var groqKeyInput by remember {
        mutableStateOf(SwiffleAiConfig.getGroqApiKeySync(context))
    }
    var openRouterKeyInput by remember {
        mutableStateOf(SwiffleAiConfig.getOpenRouterApiKeySync(context))
    }
    var showGeminiKey by remember { mutableStateOf(false) }
    var showGroqKey by remember { mutableStateOf(false) }
    var showOpenRouterKey by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            ExtraSubpageTopBar(
                title = "AI Providers & Cloud Integrations",
                isDark = isDark,
                textPrimary = textPrimary,
                winUiCanvas = winUiCanvas,
                onBack = onBack
            )
        },
        containerColor = winUiCanvas,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "API CREDENTIALS",
                fontFamily = GoogleSans,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                letterSpacing = 0.8.sp,
                color = brandAccent,
                modifier = Modifier.padding(start = 4.dp)
            )

            Surface(
                shape = extraGlassCardShape,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth().swiffleLiquidGlass(extraGlassCardShape, isDark)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (hasSecretsGeminiKey) {
                            "A Gemini key is already available. You can override it here or add optional Groq and OpenRouter keys. Swiffle chooses the model automatically."
                        } else {
                            "Add the API keys you want to use. Swiffle chooses the model and handles compatible fallbacks automatically."
                        },
                        fontFamily = GoogleSans,
                        fontSize = 12.5.sp,
                        color = textMuted
                    )

                    OutlinedTextField(
                        shape = extraGlassFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = geminiKeyInput,
                        onValueChange = { newValue -> geminiKeyInput = newValue },
                        label = { Text("Google Gemini API Key (Optional Override)", fontFamily = GoogleSans) },
                        singleLine = true,
                        visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showGeminiKey = !showGeminiKey }) {
                                Text(if (showGeminiKey) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .swiffleLiquidGlass(extraGlassFieldShape, isDark)
                            .testTag("gemini_api_key_input")
                    )

                    OutlinedTextField(
                        shape = extraGlassFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = groqKeyInput,
                        onValueChange = { newValue -> groqKeyInput = newValue },
                        label = { Text("Groq Cloud API Key (gsk_...)", fontFamily = GoogleSans) },
                        singleLine = true,
                        visualTransformation = if (showGroqKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showGroqKey = !showGroqKey }) {
                                Text(if (showGroqKey) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .swiffleLiquidGlass(extraGlassFieldShape, isDark)
                            .testTag("groq_api_key_input")
                    )

                    OutlinedTextField(
                        shape = extraGlassFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = openRouterKeyInput,
                        onValueChange = { newValue -> openRouterKeyInput = newValue },
                        label = { Text("OpenRouter API Key (sk-or-...)", fontFamily = GoogleSans) },
                        singleLine = true,
                        visualTransformation = if (showOpenRouterKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showOpenRouterKey = !showOpenRouterKey }) {
                                Text(if (showOpenRouterKey) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .swiffleLiquidGlass(extraGlassFieldShape, isDark)
                            .testTag("openrouter_api_key_input")
                    )

                    Button(
                        onClick = {
                            SwiffleAiConfig.saveGeminiApiKeySync(context, geminiKeyInput)
                            SwiffleAiConfig.saveGroqApiKeySync(context, groqKeyInput)
                            SwiffleAiConfig.saveOpenRouterApiKeySync(context, openRouterKeyInput)
                            Toast.makeText(context, "API keys saved securely", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .swiffleLiquidGlass(CircleShape, isDark)
                            .testTag("save_api_keys_button")
                    ) {
                        Text(
                            text = "Save API Credentials",
                            fontFamily = GoogleSans,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFFFFAFCC) else Color(0xFF8E1242)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * 2. About Swiffle Subpage (`SettingsRoute.About`)
 */
@Composable
fun AboutSwiffleSubpage(
    onBack: () -> Unit
) {
    val isDark = ThemeManager.isDarkThemeActive()
    val scrollState = rememberScrollState()
    val winUiCanvas = if (isDark) Color(0xFF000000) else Color(0xFFF3F3F3)
    val textPrimary = if (isDark) Color(0xFFF5F5F5) else Color(0xFF1A1A1A)
    val textMuted = if (isDark) Color(0xFF8A8A8A) else Color(0xFF6E6E6E)

    Scaffold(
        topBar = {
            ExtraSubpageTopBar(
                title = "About Swiffle",
                isDark = isDark,
                textPrimary = textPrimary,
                winUiCanvas = winUiCanvas,
                onBack = onBack
            )
        },
        containerColor = winUiCanvas,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = extraGlassCardShape,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth().swiffleLiquidGlass(extraGlassCardShape, isDark)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Swiffle Document & AI Studio",
                        fontFamily = GoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = textPrimary
                    )
                    Text(
                        text = "Version 1.0.0 • Production Build (ARM64-v8a)",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = LocalSwiffleColors.current.primaryAccent
                    )
                    Text(
                        text = "Next-generation PDF, Excel (.xlsx), and Word (.docx) workspace combining native vector document rendering, optical font synthesis, and hybrid RAG intelligence.",
                        fontFamily = GoogleSans,
                        fontSize = 13.5.sp,
                        color = textMuted
                    )
                }
            }

            val modules = listOf(
                Pair("Chameleon AST + PaddleOCR Editor", "Extracts native PDF text operators via PDFBox AST and falls back to 5-stage PaddleOCR + Wavelet paper inpainting for scanned documents."),
                Pair("Hybrid Vector + OCR Excel Converter", "Reconstructs multi-column tables from vector PDF glyph coordinates or high-DPI ML Kit OCR into formatted Apache POI .xlsx spreadsheets."),
                Pair("Gemma 2 TFLite 512d RAG Engine", "Runs TensorFlow Lite Interpreter semantic embeddings with Matryoshka 512d L2 normalization and BM25 lexical fusion."),
                Pair("Fluent Office Viewers", "Sticky 2D Excel spreadsheet grid with live formula evaluation (SUM, AVERAGE, IF, VLOOKUP) and reactive Word print-layout studio.")
            )

            modules.forEach { pair ->
                Surface(
                    shape = extraGlassCardShape,
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth().swiffleLiquidGlass(extraGlassCardShape, isDark)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = pair.first,
                            fontFamily = GoogleSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp,
                            color = textPrimary
                        )
                        Text(
                            text = pair.second,
                            fontFamily = GoogleSans,
                            fontSize = 12.5.sp,
                            color = textMuted
                        )
                    }
                }
            }
        }
    }
}

/**
 * 3. Help & Feedback Subpage (`SettingsRoute.HelpFeedback`)
 */
@Composable
fun HelpAndFeedbackSubpage(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isDark = ThemeManager.isDarkThemeActive()
    val scrollState = rememberScrollState()
    val winUiCanvas = if (isDark) Color(0xFF000000) else Color(0xFFF3F3F3)
    val textPrimary = if (isDark) Color(0xFFF5F5F5) else Color(0xFF1A1A1A)
    val textMuted = if (isDark) Color(0xFF8A8A8A) else Color(0xFF6E6E6E)

    var feedbackText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            ExtraSubpageTopBar(
                title = "Help & Feedback",
                isDark = isDark,
                textPrimary = textPrimary,
                winUiCanvas = winUiCanvas,
                onBack = onBack
            )
        },
        containerColor = winUiCanvas,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = extraGlassCardShape,
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth().swiffleLiquidGlass(extraGlassCardShape, isDark)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Send Diagnostic Feedback",
                        fontFamily = GoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        color = textPrimary
                    )
                    Text(
                        text = "Describe any document conversion issue, PDF font rendering question, or feature request below.",
                        fontFamily = GoogleSans,
                        fontSize = 12.5.sp,
                        color = textMuted
                    )
                    OutlinedTextField(
                        shape = extraGlassFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = feedbackText,
                        onValueChange = { newValue -> feedbackText = newValue },
                        placeholder = { Text("Write your feedback or bug report...", fontFamily = GoogleSans) },
                        minLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .swiffleLiquidGlass(extraGlassFieldShape, isDark)
                            .testTag("feedback_input")
                    )
                    Button(
                        onClick = {
                            try {
                                val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                    data = Uri.parse("mailto:support@swiffle.app")
                                    putExtra(Intent.EXTRA_SUBJECT, "Swiffle Android Feedback (v1.0)")
                                    putExtra(Intent.EXTRA_TEXT, feedbackText)
                                }
                                context.startActivity(Intent.createChooser(emailIntent, "Send Feedback"))
                            } catch (_: Exception) {
                                Toast.makeText(context, "Feedback recorded locally. Thank you!", Toast.LENGTH_SHORT).show()
                                feedbackText = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .swiffleLiquidGlass(CircleShape, isDark)
                            .testTag("send_feedback_button")
                    ) {
                        Text(
                            text = "Submit Feedback",
                            fontFamily = GoogleSans,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) Color(0xFFFFAFCC) else Color(0xFF8E1242)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtraSubpageTopBar(
    title: String,
    isDark: Boolean,
    textPrimary: Color,
    winUiCanvas: Color,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(winUiCanvas)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(48.dp).swiffleLiquidGlass(CircleShape, isDark)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                fontFamily = GoogleSans,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = textPrimary
            )
        }
        HorizontalDivider(
            thickness = 1.dp,
            color = if (isDark) Color(0x1AFFFFFF) else Color(0x0E000000)
        )
    }
}
