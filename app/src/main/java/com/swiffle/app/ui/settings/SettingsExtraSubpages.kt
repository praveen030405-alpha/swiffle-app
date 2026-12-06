package com.swiffle.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.ai.SwiffleAiConfig
import com.swiffle.app.ai.client.DictionaryCredit
import com.swiffle.app.ai.client.ManagedAiSession
import com.swiffle.app.ai.client.NvidiaTrialSession
import com.swiffle.app.theme.GoogleSans
import com.swiffle.app.theme.ThemeManager
import com.swiffle.app.theme.LocalSwiffleColors

private val settingsCardShape = RoundedCornerShape(20.dp)
private val settingsFieldShape = RoundedCornerShape(14.dp)

/** Cloud credentials only; Swiffle chooses and falls back between models internally. */
@Composable
fun GoogleCloudAndAiProvidersSubpage(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isDark = ThemeManager.isDarkThemeActive()
    val scrollState = rememberScrollState()

    val winUiCanvas = MaterialTheme.colorScheme.surface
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
    var nvidiaInput by remember { mutableStateOf("") }
    var nvidiaTrialConfirmed by remember { mutableStateOf(false) }
    var nvidiaError by remember { mutableStateOf(false) }
    var nvidiaEnabled by remember { mutableStateOf(NvidiaTrialSession.isEnabled()) }
    var managedActive by remember { mutableStateOf(ManagedAiSession.endpoint(context).isNotBlank()) }
    var managedUrl by remember { mutableStateOf(ManagedAiSession.endpoint(context)) }
    var managedToken by remember { mutableStateOf("") }
    var managedError by remember { mutableStateOf(false) }
    var showGeminiKey by remember { mutableStateOf(false) }
    var showGroqKey by remember { mutableStateOf(false) }
    var showOpenRouterKey by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            ExtraSubpageTopBar(
                title = "AI providers",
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
            Surface(
                shape = settingsCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Swiffle AI server", style = MaterialTheme.typography.titleMedium)
                    Text("Use your trusted HTTPS server. It receives chat text and attached excerpts and keeps the provider keys on the server. The access token is kept only until the app process closes.", color = textMuted)
                    OutlinedTextField(managedUrl, { managedUrl = it; managedError = false },
                        label = { Text("Server URL ending in /v1/ai/chat") }, singleLine = true,
                        isError = managedError, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(managedToken, { managedToken = it; managedError = false },
                        label = { Text("Server access token") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), isError = managedError,
                        modifier = Modifier.fillMaxWidth())
                    if (managedError) Text("Enter the HTTPS endpoint and the server access token, not a provider API key.", color = MaterialTheme.colorScheme.error)
                    Button(onClick = {
                        managedError = !ManagedAiSession.save(context, managedUrl, managedToken.trim())
                        if (!managedError) {
                            managedActive = true
                            NvidiaTrialSession.clear()
                            nvidiaEnabled = false
                            nvidiaInput = ""
                            nvidiaTrialConfirmed = false
                            managedToken = ""
                            Toast.makeText(context, "AI server settings saved for this session", Toast.LENGTH_SHORT).show()
                        }
                    }, enabled = managedUrl.isNotBlank() && managedToken.isNotBlank()) { Text("Use this server") }
                    if (managedActive || managedUrl.isNotBlank()) TextButton(onClick = {
                        ManagedAiSession.save(context, "", "")
                        managedActive = false
                        managedUrl = ""
                        managedToken = ""
                        managedError = false
                    }) { Text("Clear server setup") }
                }
            }

            Surface(
                shape = settingsCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NVIDIA NIM API key", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (managedActive) "Your private server handles NVIDIA. Direct keys aren’t used while it’s selected."
                        else if (nvidiaEnabled) "Direct NVIDIA NIM is enabled until this app process closes. The saved key isn’t displayed."
                        else "Optional personal key. It stays in memory until the app process closes and isn’t stored in the APK.",
                        color = textMuted
                    )
                    if (!managedActive) {
                        OutlinedTextField(nvidiaInput, { nvidiaInput = it; nvidiaError = false },
                            label = { Text("Personal NVIDIA NIM key") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            isError = nvidiaError,
                            modifier = Modifier.fillMaxWidth().testTag("nvidia_nim_api_key_input"))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = nvidiaTrialConfirmed, onCheckedChange = { nvidiaTrialConfirmed = it })
                            Text("I’ve confirmed free NVIDIA NIM trial access for this key.", color = textPrimary)
                        }
                        Text("Direct mode sends your prompt and selected excerpts to NVIDIA or your configured fallback providers. Don’t send confidential documents to provider trials.",
                            color = textMuted, style = MaterialTheme.typography.bodySmall)
                        if (nvidiaError) Text("That doesn’t look like a valid NVIDIA NIM key.", color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            nvidiaError = !NvidiaTrialSession.enable(nvidiaInput, nvidiaTrialConfirmed)
                            if (!nvidiaError) {
                                nvidiaEnabled = true
                                nvidiaInput = ""
                                nvidiaTrialConfirmed = false
                            }
                        }, enabled = nvidiaInput.isNotBlank() && nvidiaTrialConfirmed,
                            modifier = Modifier.testTag("use_nvidia_trial")) { Text("Use NVIDIA for this session") }
                        if (nvidiaEnabled) TextButton(onClick = {
                            NvidiaTrialSession.clear()
                            nvidiaEnabled = false
                            nvidiaInput = ""
                            nvidiaTrialConfirmed = false
                        }) { Text("Clear NVIDIA key") }
                    }
                }
            }

            Text(
                text = "API keys",
                fontFamily = GoogleSans,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                letterSpacing = 0.8.sp,
                color = brandAccent,
                modifier = Modifier.padding(start = 4.dp)
            )

            Surface(
                shape = settingsCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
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
                        shape = settingsFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = geminiKeyInput,
                        onValueChange = { newValue -> geminiKeyInput = newValue },
                        label = { Text("Google Gemini", fontFamily = GoogleSans) },
                        singleLine = true,
                        visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showGeminiKey = !showGeminiKey }) {
                                Text(if (showGeminiKey) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gemini_api_key_input")
                    )

                    OutlinedTextField(
                        shape = settingsFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = groqKeyInput,
                        onValueChange = { newValue -> groqKeyInput = newValue },
                        label = { Text("Groq", fontFamily = GoogleSans) },
                        singleLine = true,
                        visualTransformation = if (showGroqKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showGroqKey = !showGroqKey }) {
                                Text(if (showGroqKey) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("groq_api_key_input")
                    )

                    OutlinedTextField(
                        shape = settingsFieldShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent
                        ),
                        value = openRouterKeyInput,
                        onValueChange = { newValue -> openRouterKeyInput = newValue },
                        label = { Text("OpenRouter", fontFamily = GoogleSans) },
                        singleLine = true,
                        visualTransformation = if (showOpenRouterKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showOpenRouterKey = !showOpenRouterKey }) {
                                Text(if (showOpenRouterKey) "Hide" else "Show", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("openrouter_api_key_input")
                    )

                    Button(
                        onClick = {
                            SwiffleAiConfig.saveGeminiApiKeySync(context, geminiKeyInput)
                            SwiffleAiConfig.saveGroqApiKeySync(context, groqKeyInput)
                            SwiffleAiConfig.saveOpenRouterApiKeySync(context, openRouterKeyInput)
                            Toast.makeText(context, "API keys saved", Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_api_keys_button")
                    ) {
                        Text(
                            text = "Save keys",
                            fontFamily = GoogleSans,
                            fontWeight = FontWeight.Bold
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
    val uriHandler = LocalUriHandler.current
    val dictionaryCredit = remember { DictionaryCredit.latest }
    val winUiCanvas = MaterialTheme.colorScheme.surface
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
                shape = settingsCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Swiffle",
                        fontFamily = GoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = textPrimary
                    )
                    Text(
                        text = "Version ${com.swiffle.app.BuildConfig.VERSION_NAME}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = LocalSwiffleColors.current.primaryAccent
                    )
                    Text(
                        text = "Read, annotate and convert documents. Online AI features share relevant excerpts with your configured provider.",
                        fontFamily = GoogleSans,
                        fontSize = 13.5.sp,
                        color = textMuted
                    )
                }
            }
            Surface(
                shape = settingsCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dictionary credits", fontFamily = GoogleSans, fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp, color = textPrimary)
                    Text(
                        "Definitions and examples from English Wiktionary contributors via Free Dictionary API. " +
                            "Swiffle selects one meaning and may simplify wording or provide its own example.",
                        fontFamily = GoogleSans, fontSize = 13.sp, color = textMuted,
                    )
                    TextButton(onClick = {
                        runCatching { uriHandler.openUri(dictionaryCredit?.sourceUrl ?: "https://en.wiktionary.org/wiki/Wiktionary:Main_Page") }
                    }) {
                        Text(if (dictionaryCredit == null) "English Wiktionary" else "Open latest entry")
                    }
                    TextButton(onClick = {
                        runCatching { uriHandler.openUri(dictionaryCredit?.licenseUrl ?: "https://creativecommons.org/licenses/by-sa/4.0/") }
                    }) { Text("CC BY-SA license") }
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
    val winUiCanvas = MaterialTheme.colorScheme.surface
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
                shape = settingsCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Contact support",
                        fontFamily = GoogleSans,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        color = textPrimary
                    )
                    Text(
                        text = "Describe the issue or request. Avoid including passwords, API keys or private document text.",
                        fontFamily = GoogleSans,
                        fontSize = 12.5.sp,
                        color = textMuted
                    )
                    OutlinedTextField(
                        shape = settingsFieldShape,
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
                                Toast.makeText(context, "Could not open an email app. Your draft is still here.", Toast.LENGTH_LONG).show()
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("send_feedback_button")
                    ) {
                        Text(
                            text = "Submit Feedback",
                            fontFamily = GoogleSans,
                            fontWeight = FontWeight.Bold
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
                modifier = Modifier.size(48.dp)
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
