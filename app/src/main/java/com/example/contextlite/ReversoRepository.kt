package com.example.contextlite

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"

class BlockedException : IOException("Blocked by the site (HTTP 403/429/503)")

class ReversoRepository(context: Context) {
    private val appContext = context.applicationContext

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun search(src: Lang, trg: Lang, query: String): SearchResult {
        val url = buildUrl(src, trg, query)
        val html = try {
            httpGet(url)
        } catch (e: BlockedException) {
            // Plain HTTP got blocked: retry through a real (hidden) WebView.
            webViewGet(url)
        }
        return withContext(Dispatchers.Default) { ReversoParser.parse(html) }
    }

    private fun buildUrl(src: Lang, trg: Lang, query: String): String {
        val q = URLEncoder.encode(query.trim(), "UTF-8") // spaces -> '+', same as the site
        return "https://context.reverso.net/translation/${src.slug}-${trg.slug}/$q"
    }

    private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 404 -> ""
                resp.code == 403 || resp.code == 429 || resp.code == 503 -> throw BlockedException()
                !resp.isSuccessful -> throw IOException("HTTP ${resp.code}")
                else -> resp.body?.string().orEmpty()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun webViewGet(url: String): String {
        val html = withContext(Dispatchers.Main) {
            withTimeout(30_000) {
                suspendCancellableCoroutine<String> { cont ->
                    val wv = WebView(appContext)
                    wv.settings.javaScriptEnabled = true
                    wv.settings.userAgentString = UA
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, finishedUrl: String?) {
                            view.evaluateJavascript(
                                "(function(){return document.documentElement.outerHTML;})()"
                            ) { raw ->
                                val text = try {
                                    JSONTokener(raw).nextValue() as? String ?: ""
                                } catch (e: Exception) {
                                    ""
                                }
                                wv.destroy()
                                if (cont.isActive) cont.resume(text)
                            }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame && cont.isActive) {
                                wv.destroy()
                                cont.resumeWithException(IOException("WebView error: ${error.description}"))
                            }
                        }
                    }
                    cont.invokeOnCancellation { wv.destroy() }
                    wv.loadUrl(url)
                }
            }
        }
        if (!html.contains("examples-content") && !html.contains("no-results")) {
            throw IOException("The site blocked this request (captcha/challenge). Try again later.")
        }
        return html
    }
}
