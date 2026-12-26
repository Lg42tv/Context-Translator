package app.contexttranslator

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The Images tab: Google Translate's own image-translation page (`?op=images`) in a WebView, so the photo is sent to
 * Google exactly as on the site. The page's "Browse your files" button opens the system picker through
 * [WebChromeClient.onShowFileChooser]. The page starts with the languages of the Translation tab. Links that leave
 * Google open in the browser. The page is loaded again each time the tab is opened.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ImagesContent(vm: MainViewModel) {
    val ctx = LocalContext.current
    // The callback of the file chooser the page asked for; it must be answered exactly once.
    val chooser = remember { arrayOfNulls<ValueCallback<Array<Uri>>>(1) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        chooser[0]?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        chooser[0] = null
    }
    var loadPercent by remember { mutableIntStateOf(0) }
    var pageCanGoBack by remember { mutableStateOf(false) }
    var pageView by remember { mutableStateOf<WebView?>(null) }
    // Back goes back inside the page first (for example from the translated image to the picker).
    BackHandler(enabled = pageCanGoBack) { pageView?.goBack() }

    val startUrl = remember {
        "https://translate.google.com/?sl=${Uri.encode(vm.googleSrcCode)}&tl=${Uri.encode(vm.googleTrgCode)}" +
            "&hl=${Uri.encode(ctx.uiCode())}&op=images"
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val u = request.url
                            val web = u.scheme == "http" || u.scheme == "https"
                            val host = u.host.orEmpty()
                            if (!web || host.contains("google.") || host.endsWith("gstatic.com")) return false
                            try {
                                c.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (e: Exception) {
                                // no browser: the link does nothing
                            }
                            return true
                        }

                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            pageCanGoBack = view.canGoBack()
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            loadPercent = newProgress
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>,
                            fileChooserParams: FileChooserParams?,
                        ): Boolean {
                            chooser[0]?.onReceiveValue(null) // an older request is cancelled
                            chooser[0] = filePathCallback
                            return try {
                                picker.launch("image/*")
                                true
                            } catch (e: Exception) {
                                chooser[0] = null
                                filePathCallback.onReceiveValue(null)
                                false
                            }
                        }
                    }
                    loadUrl(startUrl)
                    pageView = this
                }
            },
            onRelease = { wv ->
                chooser[0]?.onReceiveValue(null)
                chooser[0] = null
                wv.stopLoading()
                wv.destroy()
            },
        )
        if (loadPercent in 1..99) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}
