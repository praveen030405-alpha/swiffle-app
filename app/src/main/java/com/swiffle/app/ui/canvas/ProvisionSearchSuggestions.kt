package com.swiffle.app.ui.canvas

import android.content.Intent
import android.graphics.Color
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Google Search grounding requires the associated widget to travel with the displayed answer. */
@Composable
internal fun ProvisionSearchSuggestions(html: String, modifier: Modifier = Modifier) {
    if (html.isBlank() || html.length > 50_000) return
    key(html) {
        AndroidView(
            modifier = modifier.fillMaxWidth().heightIn(min = 52.dp)
                .testTag("provision_google_search_suggestions"),
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    settings.javaScriptEnabled = false
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.setSupportMultipleWindows(false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri = request.url
                            val googleSearch = uri.scheme == "https" && (uri.port == -1 || uri.port == 443) &&
                                uri.userInfo == null && uri.path == "/search" &&
                                uri.host in setOf("www.google.com", "google.com", "www.google.co.in", "google.co.in")
                            if (request.isForMainFrame && request.hasGesture() && googleSearch) {
                                runCatching {
                                    context.startActivity(
                                        Intent.createChooser(Intent(Intent.ACTION_VIEW, uri).apply {
                                            addCategory(Intent.CATEGORY_BROWSABLE)
                                        }, null)
                                    )
                                }
                            }
                            return true
                        }
                    }
                    val head = """
                        <!doctype html><html><head>
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'">
                        </head><body style="margin:0">
                    """.trimIndent()
                    // Render the partner snippet without modifying the supplied widget or links.
                    loadDataWithBaseURL(null, head + html + "</body></html>", "text/html", "UTF-8", null)
                }
            },
            onRelease = { view -> view.stopLoading(); view.destroy() },
            update = {},
        )
    }
}
