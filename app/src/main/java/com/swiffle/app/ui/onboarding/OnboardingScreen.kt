package com.swiffle.app.ui.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiffle.app.R
import com.swiffle.app.auth.AuthState
import com.swiffle.app.auth.OrigamiAuth
import com.swiffle.app.theme.*
import com.swiffle.app.ui.components.GoogleSignInButton
import com.swiffle.app.ui.components.M3ExpressiveMorphingShapeLoader
import com.swiffle.app.ui.components.MaroonAccentRose


import com.swiffle.app.ui.components.OnboardingHaptics
import kotlinx.coroutines.launch

/** A short welcome with optional account setup. */
private enum class OnboardingStage(val index: Int) {
    GATEWAY(0),
    CREDENTIALS(1)
}

@Composable
fun OnboardingScreen(
    onStageChanged: (Int) -> Unit = {},
    onAllSetReached: () -> Unit = {},
    onOnboardingComplete: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val authState by OrigamiAuth.authState.collectAsState()

    var currentStage by rememberSaveable { mutableStateOf(OnboardingStage.GATEWAY) }
    var isSpinningAuth by remember { mutableStateOf(false) }
    var isAuthSuccess by remember { mutableStateOf(false) }
    var isExiting by remember { mutableStateOf(false) }

    LaunchedEffect(currentStage) { onStageChanged(currentStage.index) }

    fun finishIntoWorkspace() {
        if (isExiting) return
        isExiting = true
        onAllSetReached()
        // The host's existing route transition handles the visual handoff.
        onOnboardingComplete()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Black
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            StageZeroAuthGate(
                currentStage = currentStage,
                onStageChange = { currentStage = it },
                authState = authState,
                isSpinningAuth = isSpinningAuth,
                isAuthSuccess = isAuthSuccess,
                onShowMessage = { msg ->
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(msg)
                    }
                },
                onGoogleSignInClick = {
                    coroutineScope.launch {
                        isSpinningAuth = true
                        try {
                            val result = OrigamiAuth.signInWithGoogle(context)
                            result.onSuccess {
                                isAuthSuccess = true
                                finishIntoWorkspace()
                            }.onFailure { error ->
                                if (!OrigamiAuth.isUserCancellation(error)) {
                                    snackbarHostState.showSnackbar(
                                        error.localizedMessage ?: "Sign-in could not be completed. Check your connection and try again."
                                    )
                                }
                            }
                        } finally {
                            isSpinningAuth = false
                        }
                    }
                },
                onEmailSignInClick = { email, pass, _ ->
                    isSpinningAuth = true
                    coroutineScope.launch {
                        val res = OrigamiAuth.signInWithEmail(email, pass)
                        if (res.isFailure) {
                            isSpinningAuth = false
                            snackbarHostState.showSnackbar(
                                res.exceptionOrNull()?.localizedMessage ?: "Incorrect email or password. Please check your credentials and try again."
                            )
                        } else {
                            context.getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE)
                                .edit()
                                .putString("google_user_email", email)
                                .putString("user_mode", "authenticated")
                                .apply()
                            isSpinningAuth = false
                            isAuthSuccess = true
                            finishIntoWorkspace()
                        }
                    }
                },
                onEmailSignUpClick = { name, email, pass ->
                    isSpinningAuth = true
                    coroutineScope.launch {
                        val res = OrigamiAuth.signUpWithEmail(email, pass)
                        if (res.isFailure) {
                            isSpinningAuth = false
                            snackbarHostState.showSnackbar(
                                res.exceptionOrNull()?.localizedMessage ?: "Could not create account. Please verify your email and try again."
                            )
                        } else {
                            val prefs = context.getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE).edit()
                            if (name.isNotBlank()) {
                                prefs.putString("google_user_name", name)
                            }
                            prefs.putString("google_user_email", email)
                                .putString("user_mode", "authenticated")
                                .apply()
                            isSpinningAuth = false
                            isAuthSuccess = true
                            finishIntoWorkspace()
                        }
                    }
                },
                onGuestClick = {
                    context.getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE)
                        .edit()
                        .putString("user_mode", "guest")
                        .remove("google_user_email")
                        .remove("google_user_name")
                        .remove("google_user_avatar")
                        .remove("google_user_avatar_url")
                        .apply()
                    try {
                        val oldGuestAvatar = java.io.File(context.filesDir, "custom_profile_avatar.jpg")
                        if (oldGuestAvatar.exists()) oldGuestAvatar.delete()
                    } catch (_: Exception) {}
                    finishIntoWorkspace()
                }
            )
        }
    }
}

@Composable
private fun StageZeroAuthGate(
    currentStage: OnboardingStage,
    onStageChange: (OnboardingStage) -> Unit,
    authState: AuthState,
    onShowMessage: (String) -> Unit,
    onGoogleSignInClick: () -> Unit,
    onEmailSignInClick: (String, String, Boolean) -> Unit,
    onEmailSignUpClick: (String, String, String) -> Unit,
    onGuestClick: () -> Unit,
    isSpinningAuth: Boolean,
    isAuthSuccess: Boolean = false
) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    var isSignUpMode by remember { mutableStateOf(false) }

    val rightToLeft = androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl
    AnimatedContent(
        targetState = currentStage,
        transitionSpec = {
            SwiffleMotion.screenRoute(
                forward = targetState.index > initialState.index,
                rightToLeft = rightToLeft
            )
        },
        modifier = Modifier.fillMaxSize(),
        label = "onboarding_route_transition"
    ) { stage ->
        Box(modifier = Modifier.fillMaxSize()) {
            when (stage) {
                OnboardingStage.GATEWAY -> AuthSanctuaryGateway(
                    onGetStarted = {
                        isSignUpMode = false
                        onStageChange(OnboardingStage.CREDENTIALS)
                    },
                    onGuestClick = onGuestClick
                )
                OnboardingStage.CREDENTIALS -> {
                    BackHandler {
                        onStageChange(OnboardingStage.GATEWAY)
                    }
                    AuthStudioCredentialScreen(
                        isSignUpMode = isSignUpMode,
                        onToggleMode = {
                            OnboardingHaptics.performPageStepHaptic(context, view)
                            isSignUpMode = !isSignUpMode
                        },
                        onBack = { onStageChange(OnboardingStage.GATEWAY) },
                        authState = authState,
                        isSpinningAuth = isSpinningAuth,
                        isAuthSuccess = isAuthSuccess,
                        onShowMessage = onShowMessage,
                        onGoogleSignInClick = onGoogleSignInClick,
                        onEmailSignInClick = onEmailSignInClick,
                        onEmailSignUpClick = onEmailSignUpClick,
                        onGuestClick = onGuestClick
                    )
                }

            }
        }
    }
}

/**
 * ══════════════════════════════════════════════════════════════════════════════
 *  REUSABLE MILD-WHITE GLASSMORPHIC PILL BUTTONS
 * ══════════════════════════════════════════════════════════════════════════════
 */
@Composable
private fun GlassWhitePrimaryPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.98f else 1f,
        animationSpec = SwiffleMotion.SpringSpatialFast,
        label = "glass_primary_btn_scale"
    )

    val pillShape = RoundedCornerShape(999.dp)

    Box(
        modifier = modifier
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.50f
            }
            .clip(pillShape)
            .background(if (isPressed) Color(0xFFA41D47) else Color(0xFFC12553))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.30f)),
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content
        )
    }
}

@Composable
private fun GlassWhiteSecondaryPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.98f else 1f,
        animationSpec = SwiffleMotion.SpringSpatialFast,
        label = "glass_secondary_btn_scale"
    )

    val pillShape = RoundedCornerShape(999.dp)

    Box(
        modifier = modifier
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.50f
            }
            .clip(pillShape)
            .background(if (isPressed) Color(0xFF4C2032) else Color(0xFF26131D))
            .border(1.dp, Color(0xFF985E73), pillShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.22f)),
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content
        )
    }
}

/**
 * ══════════════════════════════════════════════════════════════════════════════
 *  STAGE 0: GET STARTED PAGE (DARK VOID GLASSMORPHISM + ANCHORED HERO LOGO)
 * ══════════════════════════════════════════════════════════════════════════════
 */
@Composable
private fun AuthSanctuaryGateway(
    onGetStarted: () -> Unit,
    onGuestClick: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(R.drawable.ic_swiffle_logo),
                contentDescription = null,
                modifier = Modifier.size(84.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Swiffle",
                fontFamily = ClaudeSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 40.sp,
                lineHeight = 48.sp,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Read, mark up, and convert your documents.",
                fontFamily = ClaudeSans,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                color = Color(0xFFD8BFC7),
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(34.dp))
            GlassWhitePrimaryPillButton(
                onClick = onGuestClick,
                modifier = Modifier.fillMaxWidth().testTag("continue_guest_button")
            ) {
                Text(
                    text = "Open workspace",
                    fontFamily = ClaudeSans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = Color.White
                )
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = onGetStarted,
                modifier = Modifier.testTag("get_started_button")
            ) {
                Text(
                    text = "Sign in or create an account",
                    fontFamily = ClaudeSans,
                    fontSize = 14.sp,
                    color = MaroonAccentRose
                )
            }
            Text(
                text = "No account needed to open a PDF.",
                fontFamily = ClaudeSans,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Color(0xFFD8BFC7),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * ══════════════════════════════════════════════════════════════════════════════
 *  STAGE 1: LOGIN & SIGNUP PAGE (DARK VOID GLASSMORPHISM + CLAUDE SERIF & SANS)
 * ══════════════════════════════════════════════════════════════════════════════
 */
@Composable
private fun AuthStudioCredentialScreen(
    isSignUpMode: Boolean,
    onToggleMode: () -> Unit,
    onBack: () -> Unit,
    authState: AuthState,
    isSpinningAuth: Boolean,
    isAuthSuccess: Boolean,
    onShowMessage: (String) -> Unit,
    onGoogleSignInClick: () -> Unit,
    onEmailSignInClick: (String, String, Boolean) -> Unit,
    onEmailSignUpClick: (String, String, String) -> Unit,
    onGuestClick: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()

    val sharedPref = remember { context.getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(sharedPref.getString("saved_login_email", "") ?: "") }
    var password by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(false) }
    var rememberMe by remember { mutableStateOf(sharedPref.getBoolean("remember_me_enabled", true)) }

    var hasAttemptedSubmit by remember { mutableStateOf(false) }
    var isNameTouched by remember { mutableStateOf(false) }
    var isEmailTouched by remember { mutableStateOf(false) }
    var isPasswordTouched by remember { mutableStateOf(false) }

    val emailTrimmed = email.trim()
    val isEmailFormatValid = android.util.Patterns.EMAIL_ADDRESS.matcher(emailTrimmed).matches()
    val isEmailValid = emailTrimmed.isNotEmpty() && isEmailFormatValid
    val emailError: String? = when {
        !hasAttemptedSubmit && !isEmailTouched -> null
        emailTrimmed.isEmpty() -> if (hasAttemptedSubmit) "Enter your email address to continue." else null
        !isEmailFormatValid -> "Enter a valid email address (for example, name@domain.com)."
        else -> null
    }

    val isPasswordLengthValid = password.length >= 6
    val passwordError: String? = when {
        !hasAttemptedSubmit && !isPasswordTouched -> null
        password.isEmpty() -> if (hasAttemptedSubmit) "Enter your password to continue." else null
        password.length < 6 -> "Use at least 6 characters for your password."
        else -> null
    }

    val passwordStrength: Int = remember(password) {
        if (password.isEmpty()) 0
        else {
            var score = 0
            if (password.length >= 6) score++
            if (password.length >= 10) score++
            if (password.any { it.isDigit() }) score++
            if (password.any { !it.isLetterOrDigit() } || password.any { it.isUpperCase() }) score++
            score
        }
    }

    val nameTrimmed = name.trim()
    val isNameValid = !isSignUpMode || nameTrimmed.length >= 2
    val nameError: String? = if (isSignUpMode) {
        when {
            !hasAttemptedSubmit && !isNameTouched -> null
            nameTrimmed.isEmpty() -> if (hasAttemptedSubmit) "Enter your full name to create an account." else null
            nameTrimmed.length < 2 -> "Enter at least 2 characters for your name."
            else -> null
        }
    } else null

    fun validateAndSubmit() {
        hasAttemptedSubmit = true
        isEmailTouched = true
        isPasswordTouched = true
        if (isSignUpMode) isNameTouched = true

        if (isEmailValid && isPasswordLengthValid && isNameValid) {
            focusManager.clearFocus()
            if (rememberMe) {
                sharedPref.edit()
                    .putString("saved_login_email", emailTrimmed)
                    .putBoolean("remember_me_enabled", true)
                    .apply()
            } else {
                sharedPref.edit()
                    .remove("saved_login_email")
                    .putBoolean("remember_me_enabled", false)
                    .apply()
            }
            if (isSignUpMode) {
                onEmailSignUpClick(nameTrimmed, emailTrimmed, password)
            } else {
                onEmailSignInClick(emailTrimmed, password, rememberMe)
            }
        }
    }

    val isLoading = authState is AuthState.Loading || isSpinningAuth

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Top Navigation Row (48dp Glassmorphic Back Button + Centered Swiffle Logo)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack)
                        .testTag("auth_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(
                                width = 0.8.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.24f),
                                        Color.White.copy(alpha = 0.08f)
                                    )
                                ),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Go back",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                Image(
                    painter = painterResource(id = R.drawable.ic_swiffle_logo),
                    contentDescription = "Swiffle Logo",
                    modifier = Modifier.size(44.dp)
                )

                Spacer(modifier = Modifier.size(48.dp))
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2. Editorial Page Headline in Claude Serif + Subtitle in Claude Sans
            AnimatedContent(
                targetState = isSignUpMode,
                transitionSpec = {
                    (fadeIn(tween(200)) + slideInVertically { it / 5 }).togetherWith(
                        fadeOut(tween(150)) + slideOutVertically { -it / 5 }
                    )
                },
                label = "auth_header_anim"
            ) { signUp ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = if (signUp) "Create your account" else "Welcome back",
                        fontFamily = ClaudeSerif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 32.sp,
                        lineHeight = 39.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        letterSpacing = (-0.3).sp
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = if (signUp)
                            "Sync your documents, annotations, and workspace across devices."
                        else
                            "Sign in to access your documents and workspace.",
                        fontFamily = ClaudeSans,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp,
                        color = Color(0xFFD8BFC7),
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. Obsidian Dark-Void Hairline Glass Card Surface
            val cardShape = RoundedCornerShape(20.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .clip(cardShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF27121C).copy(alpha = 0.94f),
                                Color(0xFF12080E).copy(alpha = 0.98f)
                            )
                        )
                    )
                    .border(
                        width = 0.8.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.18f),
                                Color(0xFFFCE0E8).copy(alpha = 0.10f),
                                Color.White.copy(alpha = 0.05f)
                            )
                        ),
                        shape = cardShape
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp)
                ) {
                    // A. Mild-White Glassmorphic Pill Segmented Slider (Sign in | Create account)
                    val sliderTrackShape = RoundedCornerShape(999.dp)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(sliderTrackShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.26f),
                                        Color.White.copy(alpha = 0.10f)
                                    )
                                ),
                                shape = sliderTrackShape
                            )
                            .padding(4.dp)
                    ) {
                        val tabWidth = maxWidth / 2
                        val animatedPillOffset by animateDpAsState(
                            targetValue = if (isSignUpMode) tabWidth else 0.dp,
                            animationSpec = spring(
                                dampingRatio = 0.68f,
                                stiffness = 750f
                            ),
                            label = "auth_segmented_thumb_offset"
                        )

                        val activeThumbShape = RoundedCornerShape(999.dp)
                        Box(
                            modifier = Modifier
                                .offset(x = animatedPillOffset)
                                .width(tabWidth)
                                .fillMaxHeight()
                                .clip(activeThumbShape)
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.28f),
                                            Color(0xFFFFF5F2).copy(alpha = 0.18f),
                                            Color.White.copy(alpha = 0.12f)
                                        )
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.56f),
                                            Color(0xFFFCE0E8).copy(alpha = 0.28f),
                                            Color.White.copy(alpha = 0.16f)
                                        )
                                    ),
                                    shape = activeThumbShape
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(18.dp)
                                    .align(Alignment.TopCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = 0.09f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (isSignUpMode) {
                                            hasAttemptedSubmit = false
                                            isNameTouched = false
                                            isEmailTouched = false
                                            isPasswordTouched = false
                                            onToggleMode()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Sign in",
                                    fontFamily = ClaudeSans,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = if (!isSignUpMode) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (!isSignUpMode) Color.White else Color(0xFFD8BFC7).copy(alpha = 0.78f)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        if (!isSignUpMode) {
                                            hasAttemptedSubmit = false
                                            isNameTouched = false
                                            isEmailTouched = false
                                            isPasswordTouched = false
                                            onToggleMode()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Create account",
                                    fontFamily = ClaudeSans,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = if (isSignUpMode) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSignUpMode) Color.White else Color(0xFFD8BFC7).copy(alpha = 0.78f)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // B. Full Name Input (Create account mode)
                    AnimatedVisibility(
                        visible = isSignUpMode,
                        enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                        exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
                    ) {
                        Column {
                            M3MaroonLabeledTextField(
                                label = "Full name",
                                value = name,
                                onValueChange = {
                                    name = it
                                    isNameTouched = true
                                },
                                placeholder = "Enter your full name",
                                errorText = nameError,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Person,
                                        contentDescription = null,
                                        tint = if (nameError != null) Color(0xFFFF6B6B) else Color(0xFFD8BFC7),
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Text,
                                    imeAction = ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                                )
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                    }

                    // C. Email Address Input
                    M3MaroonLabeledTextField(
                        label = "Email address",
                        value = email,
                        onValueChange = {
                            email = it
                            isEmailTouched = true
                        },
                        placeholder = "name@domain.com",
                        errorText = emailError,
                        leadingIcon = {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_material_email),
                                contentDescription = null,
                                tint = if (emailError != null) Color(0xFFFF6B6B) else Color(0xFFD8BFC7),
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = if (isEmailValid) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = "Valid email",
                                    tint = Color(0xFF81C784),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        )
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // D. Password Input
                    M3MaroonLabeledTextField(
                        label = "Password",
                        value = password,
                        onValueChange = {
                            password = it
                            isPasswordTouched = true
                        },
                        placeholder = if (isSignUpMode) "At least 6 characters" else "Enter your password",
                        errorText = passwordError,
                        visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        leadingIcon = {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_material_lock),
                                contentDescription = null,
                                tint = if (passwordError != null) Color(0xFFFF6B6B) else Color(0xFFD8BFC7),
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                Icon(
                                    imageVector = if (isPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (isPasswordVisible) "Hide password" else "Show password",
                                    tint = if (passwordError != null) Color(0xFFFF6B6B) else Color(0xFFD8BFC7),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { validateAndSubmit() }
                        )
                    )

                    if (isSignUpMode && password.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                for (bar in 1..4) {
                                    val barColor = when {
                                        passwordStrength >= bar -> when (passwordStrength) {
                                            1 -> Color(0xFFFF6B6B)
                                            2 -> Color(0xFFFFB74D)
                                            3 -> MaroonAccentRose
                                            else -> Color(0xFF81C784)
                                        }
                                        else -> Color.White.copy(alpha = 0.12f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(barColor)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val strengthLabel = when (passwordStrength) {
                                1 -> "Weak password"
                                2 -> "Fair password"
                                3 -> "Good password"
                                4 -> "Strong password"
                                else -> "Too short"
                            }
                            Text(
                                text = strengthLabel,
                                fontFamily = ClaudeSans,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = Color(0xFFD8BFC7),
                                modifier = Modifier.align(Alignment.End)
                            )
                        }
                    }

                    // Remember Me & Reset Password Row
                    if (!isSignUpMode) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        rememberMe = !rememberMe
                                        sharedPref.edit().putBoolean("remember_me_enabled", rememberMe).apply()
                                    }
                                    .padding(vertical = 4.dp, horizontal = 4.dp)
                            ) {
                                val checkShape = RoundedCornerShape(6.dp)
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(checkShape)
                                        .background(
                                            if (rememberMe) {
                                                Brush.linearGradient(
                                                    colors = listOf(
                                                        Color.White.copy(alpha = 0.28f),
                                                        Color.White.copy(alpha = 0.14f)
                                                    )
                                                )
                                            } else {
                                                Brush.linearGradient(
                                                    colors = listOf(
                                                        Color.White.copy(alpha = 0.06f),
                                                        Color.White.copy(alpha = 0.03f)
                                                    )
                                                )
                                            }
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (rememberMe) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.28f),
                                            shape = checkShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (rememberMe) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Checked",
                                            tint = Color.White,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Remember me",
                                    fontFamily = ClaudeSans,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    color = Color(0xFFD8BFC7)
                                )
                            }

                            Text(
                                text = "Reset password",
                                fontFamily = ClaudeSans,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (isEmailValid) {
                                            onShowMessage("Password reset instructions sent to $emailTrimmed.")
                                        } else {
                                            isEmailTouched = true
                                            onShowMessage("Enter your email address above to receive a reset link.")
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // E. Primary Mild-White Glassmorphic Pill Button ("Sign in" / "Create account")
                    GlassWhitePrimaryPillButton(
                        onClick = { if (!isLoading) validateAndSubmit() },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isLoading) {
                            M3ExpressiveMorphingShapeLoader(
                                size = 24.dp,
                                showCenterEmblem = false
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(
                            text = if (isSignUpMode) "Create account" else "Sign in",
                            fontFamily = ClaudeSans,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                            color = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // F. Clean Glass Divider ("or")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.14f))
                        )
                        Text(
                            text = "  or  ",
                            fontFamily = ClaudeSans,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = Color(0xFFD8BFC7)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.14f))
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // G. Mild-White Glassmorphic "Continue with Google" Pill Button
                    GoogleSignInButton(
                        onClick = {
                            focusManager.clearFocus()
                            onGoogleSignInClick()
                        },
                        isLoading = isLoading,
                        isSpinning = isSpinningAuth,
                        isSuccess = isAuthSuccess,
                        enabled = !isLoading,
                        text = "Continue with Google",
                        spinnerText = "Connecting...",
                        successText = "Signed in",
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // H. Direct Guest Access Pill Button
                    GlassWhiteSecondaryPillButton(
                        onClick = {
                            focusManager.clearFocus()
                            onGuestClick()
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Continue as guest",
                            fontFamily = ClaudeSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.5.sp,
                            color = Color.White
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

/**
 * Clean Material 3 OutlinedTextField with Always-Visible Label in Claude Sans:
 */
@Composable
private fun M3MaroonLabeledTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    errorText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val isError = errorText != null

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            fontFamily = ClaudeSans,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = if (isError) Color(0xFFFF6B6B) else Color.White
        )

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = {
                Text(
                    text = placeholder,
                    fontFamily = ClaudeSans,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = Color(0xFFD8BFC7).copy(alpha = 0.55f)
                )
            },
            textStyle = TextStyle(
                fontFamily = ClaudeSans,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = Color.White
            ),
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            isError = isError,
            visualTransformation = visualTransformation,
            singleLine = true,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Black.copy(alpha = 0.50f),
                unfocusedContainerColor = Color.Black.copy(alpha = 0.36f),
                errorContainerColor = Color.Black.copy(alpha = 0.50f),
                focusedBorderColor = Color(0xFFF78BAB),
                unfocusedBorderColor = Color(0xFF985E73),
                errorBorderColor = Color(0xFFFF6B6B),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                errorTextColor = Color.White,
                cursorColor = Color(0xFFF78BAB),
                errorCursorColor = Color(0xFFFF6B6B)
            ),
            modifier = Modifier.fillMaxWidth()
        )

        if (errorText != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = "Error",
                    tint = Color(0xFFFF6B6B),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = errorText,
                    fontFamily = ClaudeSans,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFFF6B6B)
                )
            }
        }
    }
}
