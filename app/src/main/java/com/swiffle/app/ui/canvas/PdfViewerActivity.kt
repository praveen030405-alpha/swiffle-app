package com.swiffle.app.ui.canvas

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.view.WindowManager
import java.util.function.Consumer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.runtime.mutableStateOf
import com.swiffle.app.theme.OrigamiPDFTheme
import com.swiffle.app.theme.ThemeManager
import com.swiffle.app.ui.home.getFileName
import com.swiffle.app.ui.home.getFileSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Dedicated Document-Centric Activity for opening PDFs from Third-Party Applications:
 * - Optimized for blazing-fast cold launch with zero UI-thread contention.
 * - Automatically purges from Android's Recent Apps when closed.
 * - Shows smooth Material 3 Expressive theme-adaptive Opening and Closing pills.
 */
class PdfViewerActivity : ComponentActivity() {

    private val currentUriState = mutableStateOf<Uri?>(null)
    private val currentTitleState = mutableStateOf("")
    private val activityScope = CoroutineScope(Dispatchers.IO)
    private var opening = false
    private var crossWindowBlurEnabled = false
    private val blurAvailability = Consumer<Boolean> { enabled ->
        crossWindowBlurEnabled = enabled
        if (opening) applyOpeningBackdrop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeManager.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurEnabled = getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        }
        setOpeningBlur(true)

        // The reader warms the native renderer on its IO coroutine. Don't block the
        // external viewer’s first frame with a redundant JNI load here.
        val uri = intent?.data
        if (uri == null) {
            finishAndRemoveTask()
            return
        }

        handleIncomingUri(uri)

        setContent {
            val dark = ThemeManager.isDarkThemeActive()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            OrigamiPDFTheme(darkTheme = dark) {
                val activeUri = currentUriState.value
                val activeTitle = currentTitleState.value

                if (activeUri != null) key(activeUri) {
                    PdfCanvasScreen(
                        pdfUri = activeUri,
                        pdfTitle = activeTitle,
                        onBack = { finishAndRemoveTask() },
                        isExternalWindow = true,
                        sourcePage = intent.getIntExtra("swiffle.sourcePage", 0),
                        sourceQuote = intent.getStringExtra("swiffle.sourceQuote")?.take(240),
                        openAskOnReady = intent.getBooleanExtra("swiffle.openAsk", false),
                        onOpeningChanged = ::setOpeningBlur
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(WindowManager::class.java)
                ?.addCrossWindowBlurEnabledListener(mainExecutor, blurAvailability)
        }
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(WindowManager::class.java)
                ?.removeCrossWindowBlurEnabledListener(blurAvailability)
        }
        super.onStop()
    }

    private fun setOpeningBlur(opening: Boolean) {
        if (this.opening == opening) return
        this.opening = opening
        applyOpeningBackdrop()
    }

    private fun applyOpeningBackdrop() {
        val backdrop = pdfOpeningBackdropTreatment(
            opening, crossWindowBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (backdrop.blur) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    setBlurBehindRadius((24 * resources.displayMetrics.density).toInt())
                }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
        }
        // The previous app is compositor-owned. On devices with blur disabled, dim
        // instead of attempting to capture or redraw another app's window.
        if (opening) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(backdrop.dimAmount)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
    }

    override fun finish() {
        // Bug 1: Ensure closing PDF purges the document entry from Recent Apps
        finishAndRemoveTask()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let {
            if (it != currentUriState.value) setOpeningBlur(true)
            handleIncomingUri(it)
        }
    }

    private fun handleIncomingUri(uri: Uri) {
        // Take persistable permission if granted by caller
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}

        // Instant Frame-0 Title (derived without IPC blocking)
        val initialName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Document.pdf"
        currentUriState.value = uri
        currentTitleState.value = initialName

        // Background IPC: Query true display name and save to recent documents asynchronously
        activityScope.launch {
            val trueName = getFileName(this@PdfViewerActivity, uri).takeIf { it.isNotBlank() } ?: initialName
            currentTitleState.value = trueName

            // Set document task title in Android's Recent Apps switcher
            try {
                @Suppress("DEPRECATION")
                setTaskDescription(ActivityManager.TaskDescription(trueName))
            } catch (_: Exception) {}

            saveToRecentFiles(uri, trueName)
        }
    }

    private fun saveToRecentFiles(uri: Uri, name: String) {
        try {
            val sharedPref = getSharedPreferences("OrigamiPrefs", Context.MODE_PRIVATE)
            val jsonStr = sharedPref.getString("recentFiles", "[]") ?: "[]"
            val array = JSONArray(jsonStr)
            val list = mutableListOf<JSONObject>()
            var existingSize = 0L
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                if (obj.optString("uri") == uri.toString()) {
                    existingSize = obj.optLong("size", 0L)
                } else {
                    list.add(obj)
                }
            }

            val finalSize = if (existingSize > 0) {
                existingSize
            } else {
                val queried = getFileSize(this@PdfViewerActivity, uri)
                if (queried > 0) queried else existingSize
            }

            val newObj = JSONObject().apply {
                put("uri", uri.toString())
                put("name", name)
                put("timestamp", System.currentTimeMillis())
                put("size", finalSize)
            }
            list.add(0, newObj)

            val newArray = JSONArray()
            list.take(15).forEach { newArray.put(it) }
            sharedPref.edit().putString("recentFiles", newArray.toString()).apply()
        } catch (_: Exception) {}
    }
}
