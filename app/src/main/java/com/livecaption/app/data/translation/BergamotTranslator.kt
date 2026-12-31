package com.livecaption.app.data.translation

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import com.livecaption.app.domain.engine.TextTranslationEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Owns one offline renderer per caption session. Model files are verified before construction. */
internal class BergamotTranslator(
    private val context: Context,
    private val modelFiles: Map<String, File>
) : TextTranslationEngine {
    private var view: WebView? = null
    private var bridge: Bridge? = null

    override suspend fun prepare() { requestTranslation(null) }

    override suspend fun translate(text: String): String = requestTranslation(text)

    private suspend fun requestTranslation(text: String?): String = withContext(Dispatchers.Main.immediate) {
        try {
            withTimeoutOrNull(20_000) {
                val webView = view ?: createView()
                val current = checkNotNull(bridge)
                current.ready.await()
                val reply = CompletableDeferred<String?>()
                current.reply = reply
                try {
                    val input = text?.let(JSONObject::quote) ?: "null"
                    webView.evaluateJavascript("translateCaption($input)", null)
                    reply.await() ?: error("Offline translation failed")
                } finally {
                    current.reply = null
                }
            } ?: error("Offline translation timed out")
        } catch (e: Exception) {
            destroyView()
            throw e
        }
    }

    override suspend fun release() = withContext(Dispatchers.Main.immediate) { destroyView() }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createView(): WebView {
        val current = Bridge()
        bridge = current
        return WebView(context).also { webView ->
            view = webView
            webView.settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            webView.addJavascriptInterface(current, "CaptionBridge")
            webView.webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    current.ready.completeExceptionally(IllegalStateException("Translation renderer stopped"))
                    current.reply?.complete(null)
                    if (this@BergamotTranslator.view === view) destroyView()
                    return true
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val url = request.url
                    if (url.scheme != "https" || url.encodedAuthority != HOST || request.method != "GET") {
                        return missing()
                    }
                    val path = url.encodedPath
                    return try {
                        val asset = assets[path]
                        val file = if (path?.startsWith("/model/") == true) {
                            modelFiles[path.removePrefix("/model/")]
                        } else null
                        when {
                            asset != null -> WebResourceResponse(asset, null, context.assets.open("translation${path}"))
                            file != null -> WebResourceResponse("application/octet-stream", null, file.inputStream())
                            else -> missing()
                        }
                    } catch (_: IOException) {
                        missing()
                    }
                }
            }
            webView.loadUrl("https://$HOST/index.html")
        }
    }

    private fun destroyView() {
        view?.destroy()
        view = null
        bridge = null
    }

    private class Bridge {
        val ready = CompletableDeferred<Unit>()
        @Volatile var reply: CompletableDeferred<String?>? = null

        @JavascriptInterface fun ready() { ready.complete(Unit) }
        @JavascriptInterface fun complete(text: String?) { reply?.complete(text) }
    }

    private companion object {
        const val HOST = "caption-translation.invalid"
        val assets = mapOf(
            "/index.html" to "text/html",
            "/bridge.js" to "application/javascript",
            "/worker.js" to "application/javascript",
            "/bergamot-translator-worker.js" to "application/javascript",
            "/bergamot-translator-worker.wasm" to "application/wasm"
        )

        fun missing() = WebResourceResponse(
            "text/plain", "UTF-8", 404, "Not Found", emptyMap(), "".byteInputStream()
        )
    }
}
