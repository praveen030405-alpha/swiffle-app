package com.swiffle.app.ui.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import org.json.JSONObject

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
    var askRequest by remember(uri) { mutableStateOf<PdfSelectionAsk?>(null) }
    var askSession by remember(uri) { mutableStateOf(0) }
    val view = remember(uri) { runCatching {
        createOfflineXfaView(
            context, uri,
            onRendererFailed = { rendererFailed = true },
            onAskSelection = { request ->
                askSession++
                askRequest = request
            }
        )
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
                        askRequest?.let { request ->
                            key(askSession) {
                                PdfAskSwiffleCloud(
                                    request = request,
                                    backdrop = null,
                                    dismissRequested = false,
                                    onDismiss = { askRequest = null },
                                    onDockVisibilityChange = {},
                                    thinkingBottomInset = 16.dp,
                                    answerBottomInset = 16.dp,
                                    modifier = Modifier.align(Alignment.BottomCenter).zIndex(1f)
                                        .navigationBarsPadding().imePadding().padding(horizontal = 16.dp),
                                    onOpenSource = { source ->
                                        view.revealXfaPage(source.page)
                                        askRequest = null
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createOfflineXfaView(
    context: Context,
    uri: Uri,
    onRendererFailed: () -> Unit,
    onAskSelection: (PdfSelectionAsk) -> Unit,
): XfaSelectionWebView {
    val pdfPath = "/document/${UUID.randomUUID()}"
    return XfaSelectionWebView(context, onAskSelection).apply {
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

/** Add one action without substituting a toolbar or handling WebView's selection gestures. */
internal class XfaSelectionWebView(
    context: Context,
    private val onAskSelection: (PdfSelectionAsk) -> Unit,
) : WebView(context) {
    override fun startActionMode(callback: ActionMode.Callback): ActionMode? =
        super.startActionMode(withSwiffle(callback))

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionMode(if (type == ActionMode.TYPE_FLOATING) withSwiffle(callback) else callback, type)

    private fun withSwiffle(callback: ActionMode.Callback): ActionMode.Callback =
        if (callback is SelectionActions) callback else SelectionActions(callback)

    private inner class SelectionActions(private val browser: ActionMode.Callback) : ActionMode.Callback2() {
        private var readingSelection = false

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val created = browser.onCreateActionMode(mode, menu)
            if (created) addAskAction(menu)
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            val prepared = browser.onPrepareActionMode(mode, menu)
            // Chromium may rebuild the menu as its smart selection actions arrive.
            val added = addAskAction(menu)
            return prepared || added
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            if (item.itemId != ASK_SWIFFLE_SELECTION_ID) return browser.onActionItemClicked(mode, item)
            if (readingSelection || !isAttachedToWindow || !isLocalPreview()) return true
            readingSelection = true
            // Read only on the explicit Ask tap; finishing first would clear the native selection.
            evaluateJavascript(XFA_READ_SELECTION) { raw ->
                readingSelection = false
                if (!isAttachedToWindow || !isLocalPreview()) return@evaluateJavascript
                val data = runCatching { JSONObject(raw) }.getOrNull() ?: return@evaluateJavascript
                val request = PdfSelectionAsk.from(data.optString("text")) ?: return@evaluateJavascript
                mode.finish()
                onAskSelection(request.copy(sourcePage = data.optInt("page").coerceAtLeast(0)))
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) = browser.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            // Keep device-native placement and handle anchors, not a whole-WebView rectangle.
            if (browser is ActionMode.Callback2) browser.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
    }

    private fun addAskAction(menu: Menu): Boolean {
        if (menu.findItem(ASK_SWIFFLE_SELECTION_ID) != null) return false
        // WebView uses its own resource IDs on some devices. Also recognize its localized Copy label.
        val copyLabel = context.getText(android.R.string.copy).toString()
        val copy = (0 until menu.size()).asSequence().map { menu.getItem(it) }.firstOrNull {
            it.itemId == android.R.id.copy || it.title?.toString() == copyLabel
        } ?: return false
        menu.add(Menu.NONE, ASK_SWIFFLE_SELECTION_ID, copy.order + 1, "Ask Swiffle")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        return true
    }

    private fun isLocalPreview(): Boolean = url?.let(Uri::parse)?.let {
        it.scheme == "https" && it.host == XFA_HOST && it.path == "/index.html"
    } == true

    fun revealXfaPage(page: Int) {
        if (page <= 0 || !isLocalPreview()) return
        // The page argument is a bounded Kotlin integer, not any string from the document/model.
        evaluateJavascript(
            """(() => {
                const page = document.querySelector('.paper[data-page="$page"]');
                const bar = document.querySelector('.bar');
                if (page && bar) window.scrollTo(0, window.scrollY + page.getBoundingClientRect().top - bar.offsetHeight - 4);
            })()""".trimIndent(),
            null
        )
    }
}

private val XFA_READ_SELECTION = """(() => {
    const paper = node => (node instanceof Element ? node : node?.parentElement)?.closest('.paper');
    const selection = window.getSelection();
    let text = '';
    let page = 0;
    if (selection && !selection.isCollapsed && selection.rangeCount) {
        const range = selection.getRangeAt(0);
        const first = paper(range.startContainer), last = paper(range.endContainer);
        if (first && last) {
            text = selection.toString();
            if (first === last) page = Number(first.dataset.page) || 0;
        }
    }
    if (!text.trim()) {
        const field = document.activeElement;
        const source = paper(field);
        if (source && (field instanceof HTMLInputElement || field instanceof HTMLTextAreaElement) &&
            field.readOnly && Number.isInteger(field.selectionStart) && Number.isInteger(field.selectionEnd)) {
            text = field.value.slice(field.selectionStart, field.selectionEnd);
            page = Number(source.dataset.page) || 0;
        }
    }
    return { text: text.trim().slice(0, ${PdfSelectionAsk.MAX_EXCERPT_LENGTH + 1}), page };
})()""".trimIndent()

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
