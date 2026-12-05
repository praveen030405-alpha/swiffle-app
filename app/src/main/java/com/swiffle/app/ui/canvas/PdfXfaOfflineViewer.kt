package com.swiffle.app.ui.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

private const val XFA_HOST = "appassets.androidplatform.net"
private const val XFA_START = "https://$XFA_HOST/index.html"

/** A separate web rendering surface, with no bridge or remote content. */
@Composable
internal fun PdfXfaOfflineViewer(
    context: Context,
    uri: Uri,
    onShareOriginal: () -> Unit,
    onDismiss: () -> Unit
) {
    var rendererFailed by remember(uri) { mutableStateOf(false) }
    val view = remember(uri) { runCatching {
        createOfflineXfaView(context, uri) { rendererFailed = true }
    }.getOrNull() }
    DisposableEffect(view) {
        onDispose {
            view?.stopLoading()
            view?.destroy()
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "XFA form · View only",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall
                    )
                    TextButton(onClick = onShareOriginal) { Text("Share original") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                if (rendererFailed || view == null) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("This form could not be displayed here. Share the original or try a compatible desktop PDF viewer.")
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        AndroidView(factory = { view }, modifier = Modifier.matchParentSize())
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createOfflineXfaView(context: Context, uri: Uri, onRendererFailed: () -> Unit): WebView {
    val pdfPath = "/document/${UUID.randomUUID()}"
    return WebView(context).apply {
        setBackgroundColor(Color.WHITE)
        // XFA's nested transforms have exhibited hardware clipping on older
        // Android WebView builds. Keep the workaround confined to this viewer.
        if (android.os.Build.VERSION.SDK_INT <= 34) {
            setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) settings.isAlgorithmicDarkeningAllowed = false
        settings.textZoom = 100 // PDF metrics should not inherit the browser's text scaling.
        settings.javaScriptEnabled = true // bundled PDF.js only; no native bridge is exposed
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                interceptXfaRequest(context, request, uri, pdfPath)

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) onRendererFailed()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                (view.parent as? android.view.ViewGroup)?.removeView(view)
                onRendererFailed()
                return true
            }
        }
        loadUrl("$XFA_START?source=${Uri.encode(pdfPath)}")
    }
}

private fun interceptXfaRequest(
    context: Context,
    request: WebResourceRequest,
    source: Uri,
    pdfPath: String
): WebResourceResponse {
    val url = request.url
    if (request.method != "GET" || url.scheme != "https" || url.host != XFA_HOST ||
        url.port !in listOf(-1, 443)
    ) return blockedXfaResource()
    val path = url.path ?: return blockedXfaResource()
    return try {
        if (path == pdfPath) {
            if (source.scheme !in listOf("content", "file")) return blockedXfaResource()
            val stream = openXfaOriginal(context, source) ?: return blockedXfaResource()
            WebResourceResponse("application/pdf", null, 200, "OK", mapOf("Cache-Control" to "no-store"), stream)
        } else {
            val mime = when {
                path == "/index.html" -> "text/html"
                path == "/preview.mjs" || path == "/bootstrap.js" ||
                    path == "/vendor/pdf.min.mjs" ||
                    path == "/vendor/pdf.worker.min.mjs" -> "text/javascript"
                path == "/vendor/xfa-viewer.css" -> "text/css"
                path.matches(Regex("/vendor/(cmaps|standard_fonts)/[A-Za-z0-9_.-]+")) ->
                    "application/octet-stream"
                else -> return blockedXfaResource()
            }
            WebResourceResponse(
                mime,
                if (mime.startsWith("text/")) "UTF-8" else null,
                200,
                "OK",
                mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
                if (path.startsWith("/vendor/")) openBundledXfaMember(context, path.drop(1))
                else context.assets.open("xfa$path")
            )
        }
    } catch (_: IOException) {
        blockedXfaResource()
    } catch (_: SecurityException) {
        blockedXfaResource()
    }
}

/** The same private source precedence as the regular reader; never expose these paths to WebView. */
private fun openXfaOriginal(context: Context, uri: Uri): InputStream? {
    originalLocalXfaFile(context, uri)?.let { local ->
        runCatching { local.inputStream() }.getOrNull()?.let { return it }
    }
    return context.contentResolver.openInputStream(uri)
}

internal fun originalLocalXfaFile(context: Context, uri: Uri): File? {
    val key = uri.hashCode().toUInt()
    val candidates = listOfNotNull(
        File(context.filesDir, "recent_vault/vault_$key.pdf"),
        if (uri.scheme == "file") uri.path?.let(::File) else null,
        File(context.cacheDir, "swiffle_doc_$key.pdf")
    )
    return candidates.firstOrNull { it.isFile && it.canRead() && it.length() > 0 }
}

/** Read one vetted bundled member; never unpack paths supplied by a document. */
private fun openBundledXfaMember(context: Context, name: String): InputStream {
    val zip = ZipInputStream(context.assets.open("xfa/pdfjs-bundle.zip"))
    try {
        while (true) {
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory && entry.name == name) return zip
        }
        throw IOException("Bundled XFA resource not found")
    } catch (failure: IOException) {
        zip.close()
        throw failure
    }
}

private fun blockedXfaResource() =
    WebResourceResponse(
        "text/plain",
        "UTF-8",
        404,
        "Not Found",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0))
    )
