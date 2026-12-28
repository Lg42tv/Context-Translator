package app.contexttranslator

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

private const val WEBVIEW_LIMIT_MS = 15_000L
private const val WEBVIEW_POLL_MS = 250L

/**
 * Loads one Google Translate page (the basic page, [url]) in a hidden WebView and returns its HTML once the result box
 * is there. The WebView uses Chrome's own network stack and Android's shared cookie store, with the same user agent
 * ([userAgent]) as the app's plain requests and the verify dialog, so what it collects (Google's own cookies) is sent
 * by the next plain request too.
 *
 * Throws [ChallengeException] as soon as the page ends on Google's consent page or its "unusual traffic" page (a human
 * is needed; its address is the one the verify dialog should open), [AppException] for a WebView error or when nothing
 * usable came within 15 s. Other exceptions (no WebView on the device) pass through; the caller treats them as a failure.
 */
@SuppressLint("SetJavaScriptEnabled")
internal suspend fun googlePageViaWebView(context: Context, url: String, userAgent: String): String =
    withContext(Dispatchers.Main) {
        var html = ""
        var checkUrl: String? = null
        var failure: String? = null
        var wv: WebView? = null
        try {
            val view = WebView(context)
            wv = view
            CookieManager.getInstance().setAcceptCookie(true)
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.userAgentString = userAgent
            view.webViewClient = object : WebViewClient() {
                override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failure = error.description.toString()
                }

                // A plain 429 with no check page behind it: nothing to wait for. (Google's own check page, under
                // /sorry, also answers 429, but it is the page the verify dialog should open: handled by its address.)
                override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                    if (request.isForMainFrame && errorResponse.statusCode == 429 &&
                        !request.url.path.orEmpty().startsWith("/sorry")
                    ) {
                        failure = "HTTP 429"
                    }
                }
            }
            view.loadUrl(url)
            withTimeoutOrNull(WEBVIEW_LIMIT_MS) {
                while (true) {
                    delay(WEBVIEW_POLL_MS)
                    if (failure != null) return@withTimeoutOrNull
                    val now = view.pageHtml()
                    val at = Uri.parse(view.url ?: url)
                    when (GoogleTranslate.pageState(at.host.orEmpty(), at.path.orEmpty(), 0, now)) {
                        GooglePage.REAL -> {
                            html = now
                            return@withTimeoutOrNull
                        }
                        GooglePage.CONSENT, GooglePage.SORRY -> {
                            checkUrl = at.toString()
                            return@withTimeoutOrNull
                        }
                        else -> Unit
                    }
                }
            }
        } finally {
            wv?.destroy()
        }
        val check = checkUrl
        val error = failure
        when {
            html.isNotEmpty() -> {
                try {
                    CookieManager.getInstance().flush() // keep what the page collected for the next plain request
                } catch (e: Exception) {
                }
                html
            }
            check != null -> throw ChallengeException(check, R.string.site_verification, GoogleTranslate.SITE, 429)
            error != null -> throw AppException(R.string.webview_error, GoogleTranslate.SITE, error)
            else -> throw AppException(R.string.webview_blocked, GoogleTranslate.SITE)
        }
    }

private suspend fun WebView.pageHtml(): String = suspendCancellableCoroutine { cont ->
    evaluateJavascript("(function(){return document.documentElement.outerHTML;})()") { raw ->
        val text = try {
            JSONTokener(raw).nextValue() as? String ?: ""
        } catch (e: Exception) {
            ""
        }
        if (cont.isActive) cont.resume(text)
    }
}
