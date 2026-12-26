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
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The translated picture Google made, and the text it found in it (null when the page gave none). */
class ImageTranslation(val bytes: ByteArray, val mime: String, val text: String?)

/**
 * The backend of the Images tab. Google's image translation has no public API, so the page itself does the work in a
 * hidden WebView: the picked photo is handed to the page's own upload field, then the translated picture (and, through
 * the page's own copy button, its text) is read back. Nothing here talks to Google except that page.
 *
 * **Written without ever seeing a result page** (only the empty page was available): the way the result is found
 * (see [DRIVER_JS]) is a set of guesses and every step writes to Logcat (tag SiteCheck) so it can be corrected.
 */
class GoogleImageTranslator(private val appContext: Context) {

    suspend fun translate(uri: Uri, src: String, trg: String, hl: String): ImageTranslation {
        val (bytes, mime) = withContext(Dispatchers.IO) { readImage(uri) }
        return withContext(Dispatchers.Main) {
            try {
                withTimeout(TIMEOUT_MS) { runPage(bytes, mime, src, trg, hl) }
            } catch (e: TimeoutCancellationException) {
                throw IOException("Google Translate: no translated image in time")
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runPage(bytes: ByteArray, mime: String, src: String, trg: String, hl: String): ImageTranslation {
        val done = CompletableDeferred<ImageTranslation>()
        val wv = WebView(appContext)
        try {
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.allowFileAccess = false
            wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
            wv.settings.userAgentString = REVERSO_UA // the same agent as the other Google requests and the verify dialog
            // Not on screen, but with a real size so the page lays itself out like on a desktop.
            wv.measure(
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY),
            )
            wv.layout(0, 0, 1280, 1600)
            wv.onResume()
            wv.resumeTimers()
            wv.addJavascriptInterface(Bridge(done), "CTBridge")
            var started = false
            wv.webViewClient = object : WebViewClient() {
                /** The photo is served to the page from here (same origin, so the page can fetch it). */
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url
                    if (u.host == "translate.google.com" && u.path == IMAGE_PATH) {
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
                    if (url != null && Uri.parse(url).host == "consent.google.com") {
                        // Google's consent page: the user passes it once in the verify dialog (shared cookies).
                        done.completeExceptionally(
                            ChallengeException(
                                "https://translate.google.com/?op=images",
                                R.string.site_verification, GoogleTranslate.SITE, 0,
                            ),
                        )
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (!started && url != null && Uri.parse(url).host == "translate.google.com") {
                        started = true
                        view.evaluateJavascript(DRIVER_JS, null)
                    }
                }
            }
            wv.loadUrl(
                "https://translate.google.com/?sl=${Uri.encode(src)}&tl=${Uri.encode(trg)}&hl=${Uri.encode(hl)}&op=images",
            )
            return done.await()
        } finally {
            wv.stopLoading()
            wv.removeJavascriptInterface("CTBridge")
            wv.destroy()
        }
    }

    /** What the page's script reports back (called on a background thread). */
    internal class Bridge(private val done: CompletableDeferred<ImageTranslation>) {
        @JavascriptInterface
        fun log(message: String) {
            SiteCheck.log(GoogleTranslate.SITE, "image: $message", "")
        }

        @JavascriptInterface
        fun result(dataUrl: String, text: String) {
            try {
                val mime = dataUrl.substringAfter("data:").substringBefore(";").ifEmpty { "image/png" }
                val bytes = Base64.decode(dataUrl.substringAfter("base64,"), Base64.DEFAULT)
                if (bytes.isEmpty()) throw IOException("empty image")
                done.complete(ImageTranslation(bytes, mime, text.trim().ifEmpty { null }))
            } catch (e: Exception) {
                done.completeExceptionally(e)
            }
        }

        @JavascriptInterface
        fun fail(reason: String) {
            SiteCheck.log(GoogleTranslate.SITE, "image failed: $reason", "")
            done.completeExceptionally(IOException(reason))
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
        private const val TIMEOUT_MS = 90_000L
        private const val MAX_BYTES = 10_000_000 // Google's limit is 10 485 760
        private const val IMAGE_PATH = "/__ct_image"

        /**
         * Runs inside Google's page. 1) waits for the image upload field and hands it the photo (fetched from
         * [IMAGE_PATH]) with a change event, then a drop event as a second try; 2) watches for new pictures, ignores the
         * one that is the uploaded photo itself, and waits until the others stop changing (or a new Download / Copy
         * button shows up); 3) clicks the page's own copy button with the clipboard hooked, to get the text; 4) sends
         * the picture as a data URL. On any trouble it reports the buttons it saw, to correct this script.
         */
        private val DRIVER_JS = """
(function(){
if (window.__ctStarted) return; window.__ctStarted = true;
var B = window.CTBridge;
function log(m){ try{ B.log(String(m)); }catch(e){} }
function sleep(ms){ return new Promise(function(r){ setTimeout(r, ms); }); }
function size(e){ return (e.naturalWidth||e.width||0) * (e.naturalHeight||e.height||0); }
function toUrl(b){ return new Promise(function(res,rej){ var fr=new FileReader(); fr.onload=function(){res(fr.result);}; fr.onerror=rej; fr.readAsDataURL(b); }); }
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
var copied='';
try { navigator.clipboard.writeText=function(t){ copied=String(t); return Promise.resolve(); }; } catch(e){}
try {
  var oc=document.execCommand.bind(document);
  document.execCommand=function(c){ if(c==='copy'){ var a=document.activeElement; var sel=String(window.getSelection()); if(sel) copied=sel; else if(a && a.value) copied=a.value; } return oc.apply(document, arguments); };
} catch(e){}
(async function main(){
  try {
    var inp=null;
    for (var k=0;k<40 && !inp;k++){
      var ins=document.querySelectorAll('input[type=file]');
      for (var i=0;i<ins.length;i++){ if((ins[i].accept||'').indexOf('image')>=0){ inp=ins[i]; break; } }
      if(!inp) await sleep(500);
    }
    if(!inp){ B.fail('no image upload field, buttons: '+buttons().map(function(b){return b.label;}).join('|')); return; }
    var base=new Set(cands()), baseLabels=labelSet();
    var blob=await (await fetch('/__ct_image')).blob();
    var orig=await toUrl(blob);
    var ext=blob.type==='image/png'?'png':(blob.type==='image/webp'?'webp':'jpg');
    var f=new File([blob],'photo.'+ext,{type:blob.type});
    var dt=new DataTransfer(); dt.items.add(f);
    inp.files=dt.files;
    inp.dispatchEvent(new Event('input',{bubbles:true}));
    inp.dispatchEvent(new Event('change',{bubbles:true}));
    log('photo handed to the upload field');
    var t0=Date.now(), stable=0, last='', dropped=false, cache=new Map();
    while (Date.now()-t0<80000){
      await sleep(700);
      var fresh=cands().filter(function(e){ return !base.has(e); });
      if (!dropped && fresh.length===0 && Date.now()-t0>9000){
        dropped=true;
        var z=inp; while(z && !((z.getAttribute&&z.getAttribute('jsaction')||'').indexOf('dragover')>=0)) z=z.parentElement;
        if(z){ var d2=new DataTransfer(); d2.items.add(f); z.dispatchEvent(new DragEvent('drop',{bubbles:true,cancelable:true,dataTransfer:d2})); log('tried a drop event'); }
      }
      var results=[];
      for (var i=0;i<fresh.length;i++){
        var e=fresh[i];
        if(!cache.has(e)){ try { cache.set(e, await dataUrl(e)); } catch(x){ cache.set(e, null); log('cannot read a picture: '+x); } }
        var u=cache.get(e);
        if(u && u!==orig) results.push({el:e, url:u});
      }
      var key=fresh.length+':'+results.length+':'+(results.length?size(results[results.length-1].el):0);
      stable = (key===last && results.length>0) ? stable+1 : 0; last=key;
      var newBtns=buttons().filter(function(b){ return !baseLabels[b.label]; });
      var hasNew=newBtns.some(function(b){ return /download|copy|share/i.test(b.label); });
      if (results.length>0 && ((hasNew && stable>=2) || stable>=15)){
        var text='';
        var cb=newBtns.filter(function(b){ return /copy/i.test(b.label); })[0];
        if(cb){ try{ cb.el.click(); await sleep(500); text=copied; }catch(x){ log('copy failed: '+x); } }
        else log('no copy button; new buttons: '+newBtns.map(function(b){return b.label;}).join('|'));
        B.result(results[results.length-1].url, text||'');
        return;
      }
    }
    B.fail('timeout; pictures='+cands().length+', buttons: '+buttons().map(function(b){return b.label;}).join('|'));
  } catch(e){ B.fail('script error: '+e); }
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
