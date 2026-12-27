package app.contexttranslator

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** The translated picture Google made, and the text it found in it (null when the page gave none). */
class ImageTranslation(val bytes: ByteArray, val mime: String, val text: String?, val note: String? = null)

/** The page gave no translated picture. [diagnostic] is what the page did (network calls, buttons, its HTML), if known. */
class ImageFailure(message: String, val diagnostic: String?) : IOException(message)

/**
 * The backend of the Images tab. Google's image translation has no public API, so the page itself does the work in a
 * hidden WebView: the picked photo is handed to the page's own upload field, then the translated picture (and, through
 * the page's own copy button, its text) is read back. Nothing here talks to Google except that page.
 *
 * **Written without ever seeing a result page** (only the empty page was available): the way the result is found
 * (see [DRIVER_JS]) is a set of guesses. When it fails, the page's network calls, buttons and HTML are kept in
 * [ImageFailure.diagnostic] (the Images tab can save them to a file) so the script can be corrected.
 */
class GoogleImageTranslator(private val appContext: Context) {

    /**
     * [host] is a view of the screen (the activity's content frame): the page is put into it, nearly transparent and
     * untouchable, because a page that is not attached to a window is treated as hidden and does not take its next
     * step (the real translation call never came). Without a host the page stays detached.
     */
    suspend fun translate(uri: Uri, src: String, trg: String, hl: String, host: ViewGroup? = null): ImageTranslation {
        val (bytes, mime) = withContext(Dispatchers.IO) { readImage(uri) }
        val log = StringBuilder()
        val echo = BooleanArray(1)
        AppLog.add(AppLog.IMAGES, 'I', "image ${bytes.size} bytes $mime, languages $src>$trg")
        val quick = direct(bytes, mime, src, trg, hl, log, echo)
        AppLog.add(
            AppLog.IMAGES, 'I',
            "direct request: " + (if (quick != null) "translated" else if (echo[0]) "unchanged answer" else "no translation") +
                "\n" + log.toString().trim(),
        )
        if (quick != null) return quick
        AppLog.add(AppLog.IMAGES, 'I', "starting the hidden Google page")
        return withContext(Dispatchers.Main) {
            resetWebState(deep = false)
            try {
                runPage(bytes, mime, src, trg, hl, host)
            } catch (e: ImageFailure) {
                throw ImageFailure(e.message.orEmpty(), "DIRECT REQUEST:\n$log\n\n${e.diagnostic.orEmpty()}")
            }
        }
    }

    /**
     * Google's image translation depends on the browser: the same picture translates in a current Chrome and answers
     * "cannot detect text" in older Chromium browsers. The app's usual agent says Chrome 124, which is old; this one
     * carries the version of the phone's own WebView (the page's client hints already say so).
     */
    private val imageUa: String by lazy {
        val v = try {
            Regex("Chrome/([\\d.]+)").find(WebSettings.getDefaultUserAgent(appContext))?.groupValues?.get(1)
        } catch (e: Exception) {
            null
        }
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${v ?: "139.0.0.0"} Mobile Safari/537.36"
    }

    private val client = OkHttpClient.Builder()
        .cookieJar(WebCookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun cookiesFor(url: String): String = try {
        CookieManager.getInstance().getCookie(url).orEmpty()
    } catch (e: Exception) {
        ""
    }

    /**
     * The page's own image call (batchexecute rpc `WqWDPb`) sent directly, without a page: seen in real diagnostics, the
     * request is `[["<base64>","<mime>"],"<source>","<target>"]` and a good answer is `[[<translated picture, mime>],
     * <text found>, <translated text>, <detected language>]`; when Google did not translate, the answer is only the
     * uploaded picture again (one element). That "echo" happens at random with the very same photo (it worked at one
     * time and not at another), so it is asked again a few times. Returns null when it gave no translation; the hidden
     * page is then the fallback. What happened is written to [log].
     */
    private suspend fun direct(
        bytes: ByteArray, mime: String, src: String, trg: String, hl: String, log: StringBuilder, echo: BooleanArray,
    ): ImageTranslation? = withContext(Dispatchers.IO) {
        try {
            val pageUrl = "https://translate.google.com/?sl=${Uri.encode(src)}&tl=${Uri.encode(trg)}&hl=${Uri.encode(hl)}&op=images"
            var cookies = cookiesFor("https://translate.google.com")
            val html = client.newCall(
                Request.Builder().url(pageUrl).header("User-Agent", imageUa)
                    .apply { if (cookies.isNotEmpty()) header("Cookie", cookies) }.build(),
            ).execute().use { resp ->
                val finalUrl = resp.request.url
                log.append("page HTTP ${resp.code} ${finalUrl.host}${finalUrl.encodedPath}\n")
                checkPage(finalUrl, resp.code, pageUrl)
                if (!resp.isSuccessful) return@withContext null
                val fresh = resp.headers("Set-Cookie").map { it.substringBefore(';') }.filter { it.contains('=') }
                if (fresh.isNotEmpty()) cookies = (listOf(cookies).filter { it.isNotEmpty() } + fresh).joinToString("; ")
                resp.body?.string().orEmpty()
            }
            val sid = Regex("\"FdrFJe\":\"(-?\\d+)\"").find(html)?.groupValues?.get(1)
            val bl = Regex("\"cfb2h\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            log.append("f.sid=$sid bl=$bl\n")
            if (sid == null || bl == null) return@withContext null
            val url = "https://translate.google.com/_/TranslateWebserverUi/data/batchexecute?rpcids=WqWDPb&source-path=%2F" +
                "&f.sid=${Uri.encode(sid)}&bl=${Uri.encode(bl)}&hl=${Uri.encode(hl)}&soc-app=1&soc-platform=1&soc-device=2" +
                "&_reqid=${100000 + (System.nanoTime() % 800000).toInt().let { if (it < 0) -it else it }}&rt=c"
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            // An explicit source language that is not the one in the picture gives an untranslated picture: then "auto" is tried too.
            var echoes = 0
            for (source in if (src == "auto") listOf(src) else listOf(src, "auto")) {
                val inner = "[[\"" + b64 + "\",\"$mime\"],\"$source\",\"$trg\"]"
                val outer = "[[[\"WqWDPb\"," + JSONObject.quote(inner) + ",null,\"generic\"]]]"
                for (attempt in 1..1) {
                    val req = Request.Builder().url(url)
                        .header("User-Agent", imageUa)
                        .header("Accept", "*/*")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .header("Origin", "https://translate.google.com")
                        .header("Referer", "https://translate.google.com/")
                        .header("X-Same-Domain", "1")
                        // seen on the real page's request (owner's capture); names the service the call is for
                        .header("x-goog-ext-387202953-jspb", "[\"/DataService.GetImageTranslation\"]")
                        .header("Sec-Fetch-Dest", "empty")
                        .header("Sec-Fetch-Mode", "cors")
                        .header("Sec-Fetch-Site", "same-origin")
                        .apply { if (cookies.isNotEmpty()) header("Cookie", cookies) }
                        .post(("f.req=" + URLEncoder.encode(outer, "UTF-8") + "&").toRequestBody("application/x-www-form-urlencoded;charset=utf-8".toMediaType()))
                        .build()
                    val body = client.newCall(req).execute().use { resp ->
                        checkPage(resp.request.url, resp.code, pageUrl)
                        if (!resp.isSuccessful) {
                            log.append("source $source attempt $attempt: HTTP ${resp.code}\n")
                            return@withContext null
                        }
                        resp.body?.string().orEmpty()
                    }
                    val inn = parseImageRpc(body)
                    val first = inn?.optJSONArray(0)
                    val pic = first?.optString(0).orEmpty()
                    val translated = inn?.optString(2).orEmpty()
                    if (inn != null && pic.length > 1000 && translated.isNotBlank()) {
                        val out = Base64.decode(pic, Base64.DEFAULT)
                        val note = "SUCCESS via the direct request (source $source, attempt $attempt)\nDetected: ${inn.optString(3)}\nSource text: ${inn.optString(1)}\n\n$log"
                        return@withContext ImageTranslation(out, first?.optString(1)?.ifEmpty { null } ?: "image/jpeg", translated.trim(), note)
                    }
                    if (inn != null) echoes++
                    log.append("source $source attempt $attempt: no translation (answer ${body.length} chars, ${inn?.length() ?: -1} elements)\n")
                }
            }
            echo[0] = echoes > 0
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ChallengeException) {
            // Google's consent page or an "unusual traffic" check: the tab offers "Verify in browser".
            log.append("check page: ${e.url.substringBefore('?')}\n")
            throw e
        } catch (e: Exception) {
            log.append("direct request failed: ${e.javaClass.simpleName} ${e.message}\n")
            null
        }
    }

    /**
     * Throws [ChallengeException] when Google answered with its consent page, an "unusual traffic" page (`/sorry`) or
     * HTTP 429, like the Translation tab does. The user passes it in the verify dialog (shared cookies), then the
     * picture is translated again.
     */
    private fun checkPage(finalUrl: okhttp3.HttpUrl, code: Int, requested: String) {
        val redirected = finalUrl.host.startsWith("consent.") || finalUrl.encodedPath.startsWith("/sorry")
        if (redirected || code == 429) {
            throw ChallengeException(
                if (redirected) finalUrl.toString() else requested,
                R.string.site_verification, GoogleTranslate.SITE, code,
            )
        }
    }

    /** The inner JSON of the `WqWDPb` row of a batchexecute answer, or null. */
    private fun parseImageRpc(body: String): JSONArray? {
        for (line in body.removePrefix(")]}'").lineSequence()) {
            if (!line.startsWith("[")) continue
            val outer = try { JSONArray(line) } catch (e: Exception) { continue }
            for (i in 0 until outer.length()) {
                val row = outer.optJSONArray(i) ?: continue
                if (row.optString(0) == "wrb.fr" && row.optString(1) == "WqWDPb") {
                    return try { JSONArray(row.optString(2)) } catch (e: Exception) { null }
                }
            }
        }
        return null
    }

    /**
     * The hidden page is a real Google page: it keeps things between visits (storage, cache, cookies) and a second
     * picture in the same app run behaved differently from the first. Before a run the page's storage and the
     * WebView cache are emptied; with [deep] Google's cookies are removed as well, except the consent ones, so the
     * user is not asked for consent again.
     */
    private fun resetWebState(deep: Boolean) {
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (e: Exception) {
        }
        if (deep) {
            try {
                val cm = CookieManager.getInstance()
                val keep = setOf("SOCS", "CONSENT")
                for (url in listOf("https://translate.google.com", "https://www.google.com")) {
                    val names = cm.getCookie(url).orEmpty().split(';').map { it.substringBefore('=').trim() }
                        .filter { it.isNotEmpty() && it !in keep }
                    for (n in names) {
                        for (d in listOf("", "; Domain=.google.com", "; Domain=translate.google.com", "; Domain=.translate.google.com")) {
                            cm.setCookie(url, "$n=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/$d")
                        }
                    }
                }
                cm.flush()
            } catch (e: Exception) {
            }
        }
    }

    /** A WebView that shows nothing to the user and takes no touches. */
    private class GhostWebView(c: Context) : WebView(c) {
        override fun onTouchEvent(event: MotionEvent?): Boolean = false
        override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runPage(
        bytes: ByteArray, mime: String, src: String, trg: String, hl: String, host: ViewGroup?,
    ): ImageTranslation {
        val done = CompletableDeferred<ImageTranslation>()
        val bridge = Bridge(done)
        val wv = GhostWebView(host?.context ?: appContext)
        var started = false
        var lastUrl = ""
        try {
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.allowFileAccess = false
            wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            wv.settings.userAgentString = imageUa // a current Chrome version: older ones make Google say it cannot detect text
            wv.isFocusable = false
            wv.isFocusableInTouchMode = false
            wv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (host != null) {
                // Under the app's own screen and almost transparent, but really attached and drawn.
                wv.alpha = 0.01f
                host.addView(wv, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                // No window to attach to: a real size, so the page at least lays itself out.
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY),
                )
                wv.layout(0, 0, 1280, 1600)
            }
            wv.onResume()
            wv.resumeTimers()
            wv.addJavascriptInterface(bridge, "CTBridge")
            wv.webViewClient = object : WebViewClient() {
                /** The photo is served to the page from here (same origin, so the page can fetch it). */
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url
                    if (u.host.orEmpty().startsWith("translate.google.") && u.path == IMAGE_PATH) {
                        return WebResourceResponse(
                            mime, null, 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes),
                        )
                    }
                    return null
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    val web = u.scheme == "http" || u.scheme == "https"
                    return web && !(u.host.orEmpty().contains("google.") || u.host.orEmpty().endsWith("gstatic.com"))
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    lastUrl = url.orEmpty()
                    val u = if (url != null) Uri.parse(url) else null
                    if (u != null && (u.host.orEmpty().startsWith("consent.") || u.path.orEmpty().startsWith("/sorry"))) {
                        // Google's consent page or an "unusual traffic" check: the user passes it in the verify dialog (shared cookies).
                        done.completeExceptionally(
                            ChallengeException(url.orEmpty(), R.string.site_verification, GoogleTranslate.SITE, 0),
                        )
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    lastUrl = url.orEmpty()
                    if (!started && url != null && Uri.parse(url).host.orEmpty().startsWith("translate.google.")) {
                        started = true
                        view.evaluateJavascript(DRIVER_JS, null)
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        done.completeExceptionally(ImageFailure("page error: ${error.description}", "url=${request.url}"))
                    }
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) {
                        done.completeExceptionally(
                            if (response.statusCode == 429) {
                                ChallengeException(request.url.toString(), R.string.site_verification, GoogleTranslate.SITE, 429)
                            } else {
                                ImageFailure("page HTTP ${response.statusCode}", "url=${request.url}")
                            },
                        )
                    }
                }
            }
            wv.loadUrl(
                "https://translate.google.com/?sl=${Uri.encode(src)}&tl=${Uri.encode(trg)}&hl=${Uri.encode(hl)}&op=images",
            )
            val result = withTimeoutOrNull(TIMEOUT_MS) { done.await() }
            if (result != null) return result
            throw ImageFailure("timeout", "driver started=$started, last url=$lastUrl, bridge log:\n${bridge.logText()}")
        } finally {
            wv.stopLoading()
            wv.clearCache(true)
            wv.clearHistory()
            wv.removeJavascriptInterface("CTBridge")
            host?.removeView(wv)
            wv.destroy()
        }
    }

    /** What the page's script reports back (called on a background thread). */
    internal class Bridge(private val done: CompletableDeferred<ImageTranslation>) {
        @Volatile private var diagnostic: String? = null
        private val lines = StringBuffer()

        fun logText(): String = lines.toString()

        @JavascriptInterface
        fun log(message: String) {
            lines.append(message).append('\n')
            android.util.Log.d("SiteCheck", "image: $message")
        }

        @JavascriptInterface
        fun dump(text: String) {
            val cookieNames = try {
                CookieManager.getInstance().getCookie("https://translate.google.com").orEmpty()
                    .split(';').joinToString(", ") { it.substringBefore('=').trim() }
            } catch (e: Exception) {
                "?"
            }
            diagnostic = text + "\n\nCOOKIE NAMES: " + cookieNames + "\n\nBRIDGE LOG:\n" + lines
        }

        @JavascriptInterface
        fun result(dataUrl: String, text: String, note: String) {
            try {
                val mime = dataUrl.substringAfter("data:").substringBefore(";").ifEmpty { "image/png" }
                val bytes = Base64.decode(dataUrl.substringAfter("base64,"), Base64.DEFAULT)
                if (bytes.isEmpty()) throw IOException("empty image")
                val cookieNames = try {
                    CookieManager.getInstance().getCookie("https://translate.google.com").orEmpty()
                        .split(';').joinToString(", ") { it.substringBefore('=').trim() }
                } catch (e: Exception) {
                    "?"
                }
                val full = note + "\n\nCOOKIE NAMES: " + cookieNames + "\n\nBRIDGE LOG:\n" + lines
                done.complete(ImageTranslation(bytes, mime, text.trim().ifEmpty { null }, full))
            } catch (e: Exception) {
                done.completeExceptionally(e)
            }
        }

        @JavascriptInterface
        fun fail(reason: String) {
            android.util.Log.w("SiteCheck", "image failed: $reason")
            done.completeExceptionally(ImageFailure(reason, diagnostic ?: lines.toString()))
        }
    }

    /**
     * The picked image as jpeg / png / webp under Google's 10 MB limit: sent as it is when it already is one, else
     * (other formats, or too big) decoded, scaled down and saved as jpeg.
     */
    private fun readImage(uri: Uri): Pair<ByteArray, String> {
        val cr = appContext.contentResolver
        val type = cr.getType(uri)?.lowercase()
        val raw = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Cannot read the image")
        if ((type == "image/jpeg" || type == "image/png" || type == "image/webp") && raw.size <= MAX_BYTES) {
            return raw to type
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) sample *= 2
        while (true) {
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw IOException("Not an image")
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            if (out.size() <= MAX_BYTES || sample >= 16) return out.toByteArray() to "image/jpeg"
            sample *= 2
        }
    }

    companion object {
        private const val TIMEOUT_MS = 75_000L // the page's own script gives up after 60 s and reports why
        private const val MAX_BYTES = 10_000_000 // Google's limit is 10 485 760
        private const val IMAGE_PATH = "/__ct_image"

        /**
         * Runs inside Google's page.
         * 1) Hooks fetch and XMLHttpRequest to log every call the page makes (and to keep every image the page
         *    receives), waits for the page to finish loading, then hands the page's image upload field the photo
         *    (fetched from [IMAGE_PATH]): a change event, and while the page has made no request of its own, a drop
         *    event and the change event again at intervals.
         * 2) Watches for the result: a picture the page received from the network, or a new picture / canvas in the
         *    page that is not the uploaded photo itself; waits until it stops changing (or a new Download / Copy
         *    button appears).
         * 3) Clicks the page's own copy button with the clipboard hooked, to get the text.
         * 4) Sends the picture as a data URL. On any trouble it sends [fail] with a dump of what it saw.
         */
        private val DRIVER_JS = """
(function(){
if (window.__ctStarted) return; window.__ctStarted = true;
var B = window.CTBridge;
/* A page that thinks it is hidden pauses its work: say it is visible, and make sure animation frames run. */
try { Object.defineProperty(document,'hidden',{get:function(){ return false; }}); Object.defineProperty(document,'visibilityState',{get:function(){ return 'visible'; }}); } catch(e){}
try {
  var raf0=window.requestAnimationFrame;
  window.requestAnimationFrame=function(cb){
    var done=false;
    var id=raf0.call(window,function(t){ if(!done){ done=true; cb(t); } });
    setTimeout(function(){ if(!done){ done=true; cb(performance.now()); } }, 100);
    return id;
  };
} catch(e){}
var net=[], netImgs=[], rpcImgs=[], rpcStructs={}, rpcSeen=false, rpcText='', injectedAt=0, reacted=0, evalMap={}, evalList=[];
function log(m){ try{ B.log(String(m)); }catch(e){} }
function sleep(ms){ return new Promise(function(r){ setTimeout(r, ms); }); }
function size(e){ return (e.naturalWidth||e.width||0) * (e.naturalHeight||e.height||0); }
function toUrl(b){ return new Promise(function(res,rej){ var fr=new FileReader(); fr.onload=function(){res(fr.result);}; fr.onerror=rej; fr.readAsDataURL(b); }); }
function hdrText(h){
  var o=[];
  try {
    var add=function(k,v){ k=String(k); v=String(v); o.push(/bgr/i.test(k) ? (k+': <len '+v.length+'> '+v.slice(0,70)) : (k+': '+v.slice(0,160))); };
    if(!h) return '';
    if(typeof Headers!=='undefined' && h instanceof Headers) h.forEach(function(v,k){ add(k,v); });
    else if(Array.isArray(h)) h.forEach(function(p){ add(p[0],p[1]); });
    else Object.keys(h).forEach(function(k){ add(k,h[k]); });
  } catch(e){}
  return o.join(' | ');
}
function noisy(u){ return /play\.google\.com\/log|gen_204|\/csi\b|doubleclick|\/log\?/.test(u); }
function collapse(b){ try { return String(b).replace(/(?:[A-Za-z0-9+\/=_-]|%2B|%2F|%3D){200,}/g,function(m){ return '<long '+m.length+'>'; }).slice(0,1500); } catch(e){ return ''; } }
function bodyText(b){
  try {
    if(b==null) return Promise.resolve('');
    if(typeof b==='string') return Promise.resolve(b);
    if(b instanceof URLSearchParams) return Promise.resolve(b.toString());
    if(b instanceof Blob) return b.text();
    if(b instanceof ArrayBuffer || ArrayBuffer.isView(b)) return Promise.resolve(new TextDecoder().decode(b));
    if(b instanceof FormData){ var o=[]; b.forEach(function(v,k){ o.push(k+'='+(typeof v==='string'?v:'<file '+(v.size||0)+'>')); }); return Promise.resolve(o.join('&')); }
  } catch(e){}
  return Promise.resolve('<'+((b&&b.constructor&&b.constructor.name)||typeof b)+'>');
}
function cands(){
  var out=[], all=document.querySelectorAll('img,canvas');
  for (var i=0;i<all.length;i++){
    var e=all[i];
    if (e.tagName==='IMG'){
      var s=e.currentSrc||e.src||'';
      if(!s || s.indexOf('gstatic.com')>=0) continue;
      if((e.naturalWidth||0)>=150 && (e.naturalHeight||0)>=100) out.push(e);
    } else if (e.width>=150 && e.height>=100) out.push(e);
  }
  return out;
}
function buttons(){
  var o=[], bs=document.querySelectorAll('button,[role=button],a[download]');
  for (var i=0;i<bs.length;i++){ var t=(bs[i].getAttribute('aria-label')||bs[i].textContent||'').trim(); if(t) o.push({el:bs[i], label:t.slice(0,60)}); }
  return o;
}
function labelSet(){ var s={}; buttons().forEach(function(b){ s[b.label]=1; }); return s; }
async function dataUrl(e){
  if (e.tagName==='CANVAS') return e.toDataURL('image/png');
  var s=e.currentSrc||e.src;
  if (s.indexOf('data:')===0) return s;
  var r=await fetch(s); return await toUrl(await r.blob());
}
function findImg(v){
  if(typeof v==='string'){
    var m=/^(\/9j\/|iVBORw0KGgo|UklGR)/.exec(v);
    if(m && v.length>1000){ return 'data:'+(m[1]==='/9j/'?'image/jpeg':(m[1]==='iVBORw0KGgo'?'image/png':'image/webp'))+';base64,'+v; }
    return null;
  }
  if(Array.isArray(v)){ for(var i=0;i<v.length;i++){ var r=findImg(v[i]); if(r) return r; } }
  return null;
}
function summ(v,d){
  if(typeof v==='string') return v.length>80?('<str '+v.length+'>'):v;
  if(v===null||typeof v!=='object') return v;
  if(!Array.isArray(v)) return '<obj>';
  if(d>7) return '<deep>';
  return v.map(function(x){ return summ(x,d+1); });
}
/* An answer of the page's batchexecute calls: any picture in it (a base64 jpeg / png / webp string) is kept. */
function gotRpc(url,t){
  var id=(/rpcids=([^&]+)/.exec(url)||[])[1]||'?';
  var found=0;
  try {
    t.replace(/^\)\]\}'\s*/,'').split('\n').forEach(function(ln){
      if(ln.charAt(0)!=='[') return;
      var outer=JSON.parse(ln);
      for (var i=0;i<outer.length;i++){
        var row=outer[i];
        if(row && row[0]==='wrb.fr' && typeof row[2]==='string'){
          var inner=JSON.parse(row[2]);
          rpcStructs[row[1]]=summ(inner,0);
          var img=findImg(inner);
          try { if(Array.isArray(inner) && typeof inner[2]==='string' && inner[2]) rpcText=inner[2]; } catch(e){}
          if(img){ rpcImgs.push(img); found++; }
          if(img || row[1]==='WqWDPb') rpcSeen=true;
        }
      }
    });
  } catch(e){
    log('rpc '+id+' parse failed: '+e);
    var m=/(\/9j\/[A-Za-z0-9+\/\\=]{1000,})/.exec(t);
    if(m){ rpcImgs.push('data:image/jpeg;base64,'+m[1].replace(/\\/g,'')); rpcSeen=true; found++; }
  }
  log('rpc '+id+' answered, '+found+' picture(s), '+rpcImgs.length+' in all');
}
function loadImg(u){ return new Promise(function(res,rej){ var im=new Image(); im.onload=function(){res(im);}; im.onerror=function(){ rej('cannot decode'); }; im.src=u; }); }
async function pixels(u){
  var im=await loadImg(u), c=document.createElement('canvas'); c.width=48; c.height=48;
  var x=c.getContext('2d'); x.drawImage(im,0,0,48,48);
  return {d:x.getImageData(0,0,48,48).data, w:im.naturalWidth, h:im.naturalHeight};
}
/* How different two pictures look (0 = the same, 255 = opposite), on a 48x48 copy of each. */
async function compare(a,b){
  try {
    var A=await pixels(a), Bp=await pixels(b), sum=0;
    for (var i=0;i<A.d.length;i++){ if(i%4!==3) sum+=Math.abs(A.d[i]-Bp.d[i]); }
    return {diff:sum/(A.d.length*0.75), dims:A.w+'x'+A.h+' vs '+Bp.w+'x'+Bp.h};
  } catch(e){ return {diff:-1, dims:'compare failed: '+e}; }
}
function dumpText(reason, withHtml){
  var s='REASON: '+reason+'\n\nURL: '+location.href+'\n\nNETLOG ('+net.length+'):\n'+JSON.stringify(net,null,1)+'\n\nRPC STRUCTURES: '+JSON.stringify(rpcStructs)+'\nPICTURES FROM RPC ANSWERS: '+rpcImgs.length+'\nEVALUATED PICTURES (difference to the uploaded photo, 0 = same): '+JSON.stringify(evalList)+'\nPICTURES IN PAGE: '+cands().map(function(e){ return e.tagName+' '+size(e)+' '+String(e.currentSrc||e.src||'').slice(0,80); }).join(' ; ')+'\nIMG ELEMENTS: '+Array.prototype.map.call(document.querySelectorAll('img'),function(e){ var s=e.currentSrc||e.src||''; if(s.indexOf('gstatic')>=0) return null; var cs=getComputedStyle(e); return (e.className||'')+' loading='+e.loading+' complete='+e.complete+' '+e.naturalWidth+'x'+e.naturalHeight+' display='+cs.display+' vis='+cs.visibility+' '+s.slice(0,50); }).filter(Boolean).join(' ; ')+'\n\nBUTTONS: '+buttons().map(function(b){return b.label;}).join(' | ');
  if(withHtml){
    var html=document.documentElement.outerHTML.replace(/<script[\s\S]*?<\/script>/g,'').replace(/<style[\s\S]*?<\/style>/g,'').replace(/<svg[\s\S]*?<\/svg>/g,'<svg/>');
    s+='\n\nRESOURCES LOADED BY THE PAGE (all kinds, incl. frames): '+performance.getEntriesByType('resource').slice(-250).map(function(r){ return r.initiatorType+' '+Math.round(r.transferSize||r.encodedBodySize||0)+' '+String(r.name).slice(0,160); }).join('\n')+'\n\nFRAMES: '+Array.prototype.map.call(document.querySelectorAll('iframe,form'),function(f){ return f.tagName+' '+String(f.src||f.action||'').slice(0,160); }).join(' ; ')+'\n\nHTML:\n'+html.slice(0,2500000);
  }
  return s;
}
function dump(reason){
  try { B.dump(dumpText(reason, true)); } catch(e){ log('dump failed: '+e); }
}
try {
  var of=window.fetch;
  window.fetch=function(input, init){
    var url=(typeof input==='string')?input:((input&&input.url)||'');
    var rec={t:Date.now(), kind:'fetch', method:(init&&init.method)||(input&&input.method)||'GET', url:String(url).slice(0,300)};
    var own=String(url).indexOf('__ct_image')>=0;
    var body=init&&init.body;
    try { rec.hdr=hdrText((init&&init.headers)||(input&&typeof input==='object'&&input.headers)); } catch(e){}
    if(body!=null) bodyText(body).then(function(t){ rec.req=collapse(t); }).catch(function(){});
    else if(input && typeof input==='object' && typeof input.clone==='function') { try { input.clone().text().then(function(t){ rec.req=collapse(t); }).catch(function(){}); } catch(e){} }
    if(!own){ net.push(rec); if(injectedAt && !noisy(rec.url)) reacted++; }
    return of.apply(this, arguments).then(function(resp){
      try {
        var ct=resp.headers.get('content-type')||''; rec.status=resp.status; rec.ct=ct.slice(0,60);
        if(!own){
          if(ct.indexOf('image/')===0){ resp.clone().blob().then(toUrl).then(function(u){ netImgs.push(u); rec.img=true; }).catch(function(){}); }
          else if(/json|text|protobuf|x-www/.test(ct)){ resp.clone().text().then(function(t){ rec.len=t.length; rec.head=t.slice(0,300); if(rec.url.indexOf('batchexecute')>=0) gotRpc(rec.url,t); }).catch(function(){}); }
        }
      } catch(e){}
      return resp;
    });
  };
} catch(e){ log('fetch hook failed: '+e); }
try {
  var oo=XMLHttpRequest.prototype.open, os=XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open=function(m,u){ this.__ct={t:0,kind:'xhr',method:m,url:String(u).slice(0,300),hdrs:{}}; return oo.apply(this, arguments); };
  var osh=XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.setRequestHeader=function(k,v){ try { if(this.__ct) this.__ct.hdrs[k]=v; } catch(e){} return osh.apply(this, arguments); };
  XMLHttpRequest.prototype.send=function(body){
    var rec=this.__ct, self=this;
    if(rec){
      try { rec.hdr=hdrText(rec.hdrs); delete rec.hdrs; } catch(e){}
      rec.t=Date.now(); rec.body=(typeof body==='string')?body.length:((body&&body.size)||0);
      if(typeof body==='string') rec.req=collapse(body);
      net.push(rec); if(injectedAt && !noisy(rec.url)) reacted++;
      this.addEventListener('loadend', function(){
        try {
          var ct=self.getResponseHeader('content-type')||''; rec.status=self.status; rec.ct=ct.slice(0,60);
          if(ct.indexOf('image/')===0 && self.response){
            var b=self.response;
            if(b instanceof Blob) toUrl(b).then(function(u){ netImgs.push(u); rec.img=true; });
            else if(b instanceof ArrayBuffer) toUrl(new Blob([b],{type:ct})).then(function(u){ netImgs.push(u); rec.img=true; });
          } else if(/json|text|protobuf|x-www/.test(ct) && (self.responseType===''||self.responseType==='text')){
            var t=self.responseText||''; rec.len=t.length; rec.head=t.slice(0,300); if(rec.url.indexOf('batchexecute')>=0) gotRpc(rec.url,t);
          }
        } catch(e){}
      });
    }
    return os.apply(this, arguments);
  };
} catch(e){ log('xhr hook failed: '+e); }
var copied='';
try { navigator.clipboard.writeText=function(t){ copied=String(t); return Promise.resolve(); }; } catch(e){}
try {
  var oc=document.execCommand.bind(document);
  document.execCommand=function(c){ if(c==='copy'){ var a=document.activeElement; var sel=String(window.getSelection()); if(sel) copied=sel; else if(a && a.value) copied=a.value; } return oc.apply(document, arguments); };
} catch(e){}
(async function main(){
  try {
    for (var w=0; w<50 && document.readyState!=='complete'; w++) await sleep(200);
    await sleep(2500); // let the page's own script start listening
    log('page at '+location.search);
    if(!/op=images/.test(location.search)){
      var tab=buttons().filter(function(b){ return /^image translation/i.test(b.label); })[0];
      if(tab){ tab.el.click(); log('opened the image translation tab'); await sleep(1500); }
    }
    var inp=null;
    for (var k=0;k<40 && !inp;k++){
      var ins=document.querySelectorAll('input[type=file]');
      for (var i=0;i<ins.length;i++){ if((ins[i].accept||'').indexOf('image')>=0){ inp=ins[i]; break; } }
      if(!inp) await sleep(500);
    }
    if(!inp){ dump('no image upload field'); B.fail('no image upload field'); return; }
    var base=new Set(cands());
    var blob=await (await fetch('/__ct_image')).blob();
    var orig=await toUrl(blob);
    var ext=blob.type==='image/png'?'png':(blob.type==='image/webp'?'webp':'jpg');
    function give(kind){
      var f=new File([blob],'photo.'+ext,{type:blob.type});
      var dt=new DataTransfer(); dt.items.add(f);
      if(!injectedAt) injectedAt=Date.now();
      if(kind==='change'){
        inp.files=dt.files;
        inp.dispatchEvent(new Event('input',{bubbles:true}));
        inp.dispatchEvent(new Event('change',{bubbles:true}));
      } else {
        var z=inp; while(z && !((z.getAttribute&&z.getAttribute('jsaction')||'').indexOf('dragover')>=0)) z=z.parentElement;
        if(!z) z=document.body;
        z.dispatchEvent(new DragEvent('drop',{bubbles:true,cancelable:true,dataTransfer:dt}));
      }
      log('photo handed over ('+kind+')');
    }
    /* All pictures the page has produced so far, each compared with the uploaded photo. */
    var cache=new Map();
    async function evaluate(){
      var list=[];
      rpcImgs.forEach(function(u,i){ list.push({k:'rpc'+i,u:u}); });
      netImgs.forEach(function(u,i){ list.push({k:'net'+i,u:u}); });
      var fresh=cands().filter(function(e){ return !base.has(e); });
      for (var i=0;i<fresh.length;i++){
        var e=fresh[i];
        if(!cache.has(e)){ try { cache.set(e, await dataUrl(e)); } catch(x){ cache.set(e,null); } }
        if(cache.get(e)) list.push({k:'dom'+i,u:cache.get(e)});
      }
      for (var j=0;j<list.length;j++){
        var key=list[j].u.length+':'+list[j].u.slice(-48);
        if(!evalMap[key]){
          var r=await compare(orig, list[j].u);
          evalMap[key]={k:list[j].k,u:list[j].u,diff:r.diff,dims:r.dims};
          evalList.push({k:list[j].k,len:list[j].u.length,diff:Math.round(r.diff*100)/100,dims:r.dims});
        }
      }
      var best=null;
      Object.keys(evalMap).forEach(function(k){ var c=evalMap[k]; if(!best || c.diff>=best.diff) best=c; });
      return best;
    }
    async function finish(best, why){
      await sleep(1200); // let the page show its result buttons
      var text=rpcText; /* the page's own answer carries the translated text */
      if(!text){
        var cb=buttons().filter(function(b){ return /^copy text/i.test(b.label); })[0];
        if(cb){ try{ cb.el.click(); await sleep(700); text=copied; }catch(x){ log('copy failed: '+x); } } else log('no copy button');
      }
      var note='';
      note=dumpText(why||(text?'SUCCESS (kept for comparison)':'picture found, but no text'), false)+'\n\nCHOSEN PICTURE: '+best.k+' diff '+best.diff+'\nTEXT FOUND: '+JSON.stringify(text);
      B.result(best.u, text||'', note);
    }
    var plan=[['change',0],['drop',9000],['change',20000],['drop',30000],['change',42000]];
    var t0=Date.now(), step=0, firstRpc=0;
    while (Date.now()-t0<60000){
      while (step<plan.length && Date.now()-t0>=plan[step][1]){
        if(step===0 || reacted===0) give(plan[step][0]);
        step++;
      }
      await sleep(700);
      // pictures marked lazy are never loaded by a page that is not on screen: load them
      Array.prototype.forEach.call(document.querySelectorAll('img[loading=lazy]'),function(i){ i.loading='eager'; });
      if(rpcSeen && !firstRpc) firstRpc=Date.now();
      var best=await evaluate();
      if(best){
        if(best.diff<0){ await finish(best,'could not compare the picture with the photo'); return; }
        if(best.diff>=1.5){ await finish(best,''); return; }
        if(firstRpc && Date.now()-firstRpc>8000){ dump('the picture looks unchanged (difference '+best.diff.toFixed(2)+')'); B.fail('unchanged: difference '+best.diff.toFixed(2)); return; }
      } else if(firstRpc && Date.now()-firstRpc>8000){
        dump('the page answered without a picture'); B.fail('no picture in the answer'); return;
      }
    }
    dump('timeout'); B.fail('timeout');
  } catch(e){ dump('script error: '+e); B.fail('script error: '+e); }
})();
})();
"""
    }
}

/** A picture to show on screen: at most [maxSide] pixels on the long side. */
fun decodeForScreen(bytes: ByteArray, maxSide: Int = 2048): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

fun ImageTranslation.fileName(): String {
    val ext = when (mime) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }
    return "translated_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "." + ext
}

/** Saves the picture in the Download folder (Android 10+, no permission needed). true when it worked. */
@RequiresApi(29)
fun saveToDownloads(ctx: Context, img: ImageTranslation): Boolean {
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, img.fileName())
        put(MediaStore.Downloads.MIME_TYPE, img.mime)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
    return try {
        val out = resolver.openOutputStream(uri) ?: throw IOException("no stream")
        out.use { it.write(img.bytes) }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        false
    }
}
