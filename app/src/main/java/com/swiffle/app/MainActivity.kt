package com.swiffle.app

import android.animation.ValueAnimator
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.swiffle.app.theme.OrigamiPDFTheme
import com.swiffle.app.theme.SwiffleMotion
import com.swiffle.app.ui.splash.SplashScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    window.setBackgroundDrawableResource(R.drawable.bg_window_maroon)

    val isDirectViewIntent = intent?.action == android.content.Intent.ACTION_VIEW
    val playLaunchMotion = savedInstanceState == null && !isDirectViewIntent &&
        ValueAnimator.areAnimatorsEnabled()
    val nativeSplashExited = CompletableDeferred<Unit>()
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        try {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
                nativeSplashExited.complete(Unit)
            }
        } catch (_: Exception) {
            nativeSplashExited.complete(Unit)
        }
    } else {
        nativeSplashExited.complete(Unit)
    }

    enableEdgeToEdge()
    com.swiffle.app.theme.ThemeManager.init(this)

    // Forward any external document open intents to dedicated document viewers
    if (intent?.action == android.content.Intent.ACTION_VIEW && intent?.data != null) {
        val uri = intent.data!!
        val fileName = try { com.swiffle.app.ui.home.getFileName(this, uri).lowercase() } catch (_: Exception) { "" }
        val mime = intent.type?.lowercase() ?: ""

        val isOfficeOrDoc = fileName.endsWith(".xlsx") || fileName.endsWith(".xls") || fileName.endsWith(".csv") ||
                fileName.endsWith(".docx") || fileName.endsWith(".doc") || fileName.endsWith(".md") ||
                fileName.endsWith(".markdown") || fileName.endsWith(".html") || fileName.endsWith(".htm") ||
                mime.contains("spreadsheet") || mime.contains("excel") || mime.contains("csv") ||
                mime.contains("word") || mime.contains("document") || mime.contains("markdown") || mime.contains("html")

        val targetClass = if (isOfficeOrDoc) {
            com.swiffle.app.ui.viewer.UniversalViewerActivity::class.java
        } else {
            com.swiffle.app.ui.canvas.PdfViewerActivity::class.java
        }

        val viewerIntent = android.content.Intent(this, targetClass).apply {
            data = intent.data
            action = android.content.Intent.ACTION_VIEW
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                    android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    (intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = intent.clipData
        }
        startActivity(viewerIntent)
        finish()
        return
    }

    // Offload disk I/O and Rust engine bootstrap to background thread so Compose renders immediately on frame 0
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
        try {
            val documentsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS)
            val origamiDir = java.io.File(documentsDir, "ORIGAMI PDF")
            if (!origamiDir.exists()) {
                origamiDir.mkdirs()
            }
        } catch (_: Exception) {}

        try {
            if (NativeEngine.load()) {
                val greeting = NativeEngine.initEngine("Android")
                android.util.Log.d("OrigamiCore", greeting)
            } else {
                android.util.Log.e("OrigamiCore", "Failed to load native engine")
            }
        } catch (e: Throwable) {
            android.util.Log.e("OrigamiCore", "NativeEngine init exception", e)
        }
    }

    val sharedPref = getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE)
    val hasCompletedOnboarding = sharedPref.getBoolean("hasCompletedOnboarding_v9_statemachine", false)
    val isUserPermanentlyLoggedIn = hasCompletedOnboarding
    setContent {
      var showLaunch by remember { mutableStateOf(playLaunchMotion) }
      val launchProgress = remember { Animatable(if (playLaunchMotion) 0f else 1f) }
      val launchDrawn = remember { CompletableDeferred<Unit>() }
      var showOnboarding by remember {
          mutableStateOf(!isUserPermanentlyLoggedIn && !isDirectViewIntent)
      }
      var onboardingStageIndex by remember { mutableIntStateOf(0) }
      var isOnboardingAllSet by remember { mutableStateOf(false) }

      LaunchedEffect(playLaunchMotion) {
          if (playLaunchMotion) {
              // Don't spend any of the color fade behind Android's launch overlay. The
              // deadline is only a fallback for hosts that did not show a starting window.
              launchDrawn.await()
              withTimeoutOrNull(120) { nativeSplashExited.await() }
              withFrameNanos { }
              launchProgress.animateTo(1f, tween(620, easing = LinearEasing))
              showLaunch = false
          }
      }

      val isDarkThemeActive = com.swiffle.app.theme.ThemeManager.isDarkThemeActive()
      LaunchedEffect(showLaunch, isDarkThemeActive) {
          if (!showLaunch) {
              window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
                  if (isDarkThemeActive) android.graphics.Color.BLACK else android.graphics.Color.WHITE
              ))
              WindowCompat.getInsetsController(window, window.decorView).apply {
                  isAppearanceLightStatusBars = !isDarkThemeActive
                  isAppearanceLightNavigationBars = !isDarkThemeActive
              }
          }
      }
      OrigamiPDFTheme(darkTheme = isDarkThemeActive) {
          val externalPdfUri = if (isDirectViewIntent) intent?.data else null
          val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
          Surface(
              modifier = Modifier.fillMaxSize(),
              color = if (isDarkThemeActive) Color.Black else Color.White
          ) {
              Box(modifier = Modifier.fillMaxSize()) {
                  androidx.compose.animation.AnimatedContent(
                      targetState = if (showOnboarding) "onboarding" else "main",
                      modifier = Modifier.fillMaxSize().clipToBounds(),
                      transitionSpec = {
                          SwiffleMotion.screenRoute(
                              forward = targetState == "main",
                              standalone = true
                          )
                      },
                      label = "app_content_transition"
                  ) { screen ->
                      when (screen) {
                          "onboarding" -> {
                              com.swiffle.app.ui.onboarding.OnboardingScreen(
                                  onStageChanged = { stageIdx -> onboardingStageIndex = stageIdx },
                                  onAllSetReached = { isOnboardingAllSet = true },
                                  onOnboardingComplete = {
                                      sharedPref.edit()
                                          .putBoolean("hasCompletedOnboarding", true)
                                          .putBoolean("hasCompletedOnboarding_v9_statemachine", true)
                                          .putBoolean("is_user_logged_in", true)
                                          .apply()
                                      showOnboarding = false
                                  }
                              )
                          }
                          else -> {
                              var showConvert by remember { mutableStateOf(false) }
                              var showSettings by remember { mutableStateOf(false) }
                              var showAiChat by remember { mutableStateOf(false) }
                              var activePdfUri by remember { mutableStateOf<android.net.Uri?>(null) }

                              androidx.activity.compose.BackHandler(enabled = showConvert || showAiChat || showSettings) {
                                  when {
                                      showAiChat -> showAiChat = false
                                      showSettings -> showSettings = false
                                      showConvert -> showConvert = false
                                  }
                              }

                              val activeMainDestination = when {
                                  showAiChat -> "aichat"
                                  showSettings -> "settings"
                                  showConvert -> "convert"
                                  else -> "home"
                              }

                              androidx.compose.animation.AnimatedContent(
                                  targetState = activeMainDestination,
                                  modifier = Modifier.fillMaxSize().clipToBounds(),
                                  transitionSpec = {
                                      SwiffleMotion.screenRoute(
                                          forward = targetState != "home",
                                          standalone = initialState != "home" && targetState != "home",
                                          rightToLeft = rightToLeft
                                      )
                                  },
                                  label = "main_nav"
                              ) { destination ->
                                  when (destination) {
                                      "aichat" -> {
                                          com.swiffle.app.ui.chat.SwiffleAiChatScreen(
                                              onBack = { showAiChat = false }
                                          )
                                      }
                                      "convert" -> {
                                          com.swiffle.app.ui.convert.ImageToPdfScreen(
                                              onBack = { showConvert = false },
                                              onOpenPdf = { uri, _ ->
                                                  activePdfUri = uri
                                                  showConvert = false
                                              }
                                          )
                                      }
                                      "settings" -> {
                                          com.swiffle.app.ui.settings.SettingsScreen(
                                              onBack = { showSettings = false },
                                              onLogout = {
                                                  // Let the root workspace-to-welcome handoff run alone.
                                                  kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                                      com.swiffle.app.auth.OrigamiAuth.signOut(this@MainActivity)
                                                  }
                                                  sharedPref.edit()
                                                      .putBoolean("hasCompletedOnboarding", false)
                                                      .putBoolean("hasCompletedOnboarding_v9_statemachine", false)
                                                      .putBoolean("is_user_logged_in", false)
                                                      .remove("google_user_email")
                                                      .remove("google_user_name")
                                                      .remove("google_user_avatar")
                                                      .remove("google_user_avatar_url")
                                                      .remove("user_mode")
                                                      .apply()
                                                  try {
                                                      val avatarFile = java.io.File(filesDir, "custom_profile_avatar.jpg")
                                                      if (avatarFile.exists()) avatarFile.delete()
                                                  } catch (_: Exception) {}
                                                  onboardingStageIndex = 0
                                                  isOnboardingAllSet = false
                                                  showOnboarding = true
                                              }
                                          )
                                      }
                                      else -> {
                                          com.swiffle.app.ui.home.HomeScreen(
                                              externalPdfUri = activePdfUri ?: externalPdfUri,
                                              onConsumeExternalPdf = { activePdfUri = null },
                                              onConvert = { showConvert = true },
                                              onOpenSettings = { showSettings = true },
                                              onOpenAiChat = { showAiChat = true },
                                              onLogout = {
                                                  kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                                      com.swiffle.app.auth.OrigamiAuth.signOut(this@MainActivity)
                                                  }
                                                  sharedPref.edit()
                                                      .putBoolean("hasCompletedOnboarding", false)
                                                      .putBoolean("hasCompletedOnboarding_v9_statemachine", false)
                                                      .putBoolean("is_user_logged_in", false)
                                                      .remove("google_user_email")
                                                      .remove("google_user_name")
                                                      .remove("google_user_avatar")
                                                      .remove("google_user_avatar_url")
                                                      .remove("user_mode")
                                                      .apply()
                                                  try {
                                                      val avatarFile = java.io.File(filesDir, "custom_profile_avatar.jpg")
                                                      if (avatarFile.exists()) avatarFile.delete()
                                                  } catch (_: Exception) {}
                                                  onboardingStageIndex = 0
                                                  isOnboardingAllSet = false
                                                  showOnboarding = true
                                              }
                                          )
                                      }
                                  }
                              }
                          }
                      }
                  }
                  if (showLaunch) {
                      SplashScreen(
                          progress = { launchProgress.value },
                          onFirstDraw = { launchDrawn.complete(Unit) }
                      )
                  }
              }
          }
      }
    }
  }
}
