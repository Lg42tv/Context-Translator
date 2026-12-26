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
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    suspend fun translate(uri: Uri, src: String, trg: String, hl: String): ImageTranslation {
        val (bytes, mime) = withContext(Dispatchers.IO) { readImage(uri) }
        return withContext(Dispatchers.Main) { runPage(bytes, mime, src, trg, hl) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runPage(bytes: ByteArray, mime: String, src: String, trg: String, hl: String): ImageTranslation {
        val done = CompletableDeferred<ImageTranslation>()
        val bridge = Bridge(done)
        val wv = WebView(appContext)
        var started = false
        var lastUrl = ""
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
                            ImageFailure("page HTTP ${response.statusCode}", "url=${request.url}"),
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
            wv.removeJavascriptInterface("CTBridge")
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
            SiteCheck.log(GoogleTranslate.SITE, "image: $message", "")
        }

        @JavascriptInterface
        fun dump(text: String) {
            diagnostic = text + "\n\nBRIDGE LOG:\n" + lines
        }

        @JavascriptInterface
        fun result(dataUrl: String, text: String, note: String) {
            try {
                val mime = dataUrl.substringAfter("data:").substringBefore(";").ifEmpty { "image/png" }
                val bytes = Base64.decode(dataUrl.substringAfter("base64,"), Base64.DEFAULT)
                if (bytes.isEmpty()) throw IOException("empty image")
                done.complete(ImageTranslation(bytes, mime, text.trim().ifEmpty { null }, note.ifEmpty { null }))
            } catch (e: Exception) {
                done.completeExceptionally(e)
            }
        }

        @JavascriptInterface
        fun fail(reason: String) {
            SiteCheck.log(GoogleTranslate.SITE, "image failed: $reason", "")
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
var net=[], netImgs=[], injectedAt=0, reacted=0;
function log(m){ try{ B.log(String(m)); }catch(e){} }
function sleep(ms){ return new Promise(function(r){ setTimeout(r, ms); }); }
function size(e){ return (e.naturalWidth||e.width||0) * (e.naturalHeight||e.height||0); }
function toUrl(b){ return new Promise(function(res,rej){ var fr=new FileReader(); fr.onload=function(){res(fr.result);}; fr.onerror=rej; fr.readAsDataURL(b); }); }
function noisy(u){ return /play\.google\.com\/log|gen_204|\/csi\b|doubleclick|\/log\?/.test(u); }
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
var rpcImg=null, rpcSeen=false, rpcStruct=null;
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
/* The page's own image translation call: batchexecute rpc WqWDPb, whose answer holds the finished picture as base64. */
function parseRpc(t){
  try {
    var lines=t.replace(/^\)\]\}'\s*/,'').split('\n');
    var outer=JSON.parse(lines[1]);
    for (var i=0;i<outer.length;i++){
      var row=outer[i];
      if(row && row[0]==='wrb.fr' && row[1]==='WqWDPb' && typeof row[2]==='string'){
        var inner=JSON.parse(row[2]);
        return {img:findImg(inner), struct:summ(inner,0)};
      }
    }
  } catch(e){ log('rpc parse failed: '+e); }
  var m=/(\/9j\/[A-Za-z0-9+\/\\=]{1000,})/.exec(t);
  if(m) return {img:'data:image/jpeg;base64,'+m[1].replace(/\\/g,''), struct:'(found by pattern)'};
  return null;
}
function gotRpc(t){
  rpcSeen=true;
  var r=parseRpc(t);
  if(r){ rpcImg=r.img; rpcStruct=r.struct; log('rpc WqWDPb parsed, image '+(r.img?r.img.length:'none')); }
  else log('rpc WqWDPb could not be parsed');
}
function dumpText(reason, withHtml){
  var s='REASON: '+reason+'\n\nURL: '+location.href+'\n\nNETLOG ('+net.length+'):\n'+JSON.stringify(net,null,1)+'\n\nIMAGES RECEIVED FROM NETWORK: '+netImgs.length+'\nPICTURES IN PAGE: '+cands().map(function(e){ return e.tagName+' '+size(e)+' '+String(e.currentSrc||e.src||'').slice(0,80); }).join(' ; ')+'\n\nRPC WqWDPb: seen='+rpcSeen+' image='+(rpcImg?rpcImg.length:'none')+'\nRPC STRUCTURE: '+JSON.stringify(rpcStruct)+'\n\nBUTTONS: '+buttons().map(function(b){return b.label;}).join(' | ');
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
    if(!own){ net.push(rec); if(injectedAt && !noisy(rec.url)) reacted++; }
    return of.apply(this, arguments).then(function(resp){
      try {
        var ct=resp.headers.get('content-type')||''; rec.status=resp.status; rec.ct=ct.slice(0,60);
        if(!own){
          if(ct.indexOf('image/')===0){ resp.clone().blob().then(toUrl).then(function(u){ netImgs.push(u); rec.img=true; }).catch(function(){}); }
          else if(/json|text|protobuf|x-www/.test(ct)){ resp.clone().text().then(function(t){ rec.len=t.length; rec.head=t.slice(0,300); if(rec.url.indexOf('rpcids=WqWDPb')>=0) gotRpc(t); }).catch(function(){}); }
        }
      } catch(e){}
      return resp;
    });
  };
} catch(e){ log('fetch hook failed: '+e); }
try {
  var oo=XMLHttpRequest.prototype.open, os=XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open=function(m,u){ this.__ct={t:0,kind:'xhr',method:m,url:String(u).slice(0,300)}; return oo.apply(this, arguments); };
  XMLHttpRequest.prototype.send=function(body){
    var rec=this.__ct, self=this;
    if(rec){
      rec.t=Date.now(); rec.body=(typeof body==='string')?body.length:((body&&body.size)||0);
      net.push(rec); if(injectedAt && !noisy(rec.url)) reacted++;
      this.addEventListener('loadend', function(){
        try {
          var ct=self.getResponseHeader('content-type')||''; rec.status=self.status; rec.ct=ct.slice(0,60);
          if(ct.indexOf('image/')===0 && self.response){
            var b=self.response;
            if(b instanceof Blob) toUrl(b).then(function(u){ netImgs.push(u); rec.img=true; });
            else if(b instanceof ArrayBuffer) toUrl(new Blob([b],{type:ct})).then(function(u){ netImgs.push(u); rec.img=true; });
          } else if(/json|text|protobuf|x-www/.test(ct) && (self.responseType===''||self.responseType==='text')){
            var t=self.responseText||''; rec.len=t.length; rec.head=t.slice(0,300); if(rec.url.indexOf('rpcids=WqWDPb')>=0) gotRpc(t);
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
    var inp=null;
    for (var k=0;k<40 && !inp;k++){
      var ins=document.querySelectorAll('input[type=file]');
      for (var i=0;i<ins.length;i++){ if((ins[i].accept||'').indexOf('image')>=0){ inp=ins[i]; break; } }
      if(!inp) await sleep(500);
    }
    if(!inp){ dump('no image upload field'); B.fail('no image upload field'); return; }
    var base=new Set(cands()), baseLabels=labelSet();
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
    var plan=[['change',0],['drop',9000],['change',20000],['drop',30000],['change',42000]];
    var t0=Date.now(), stable=0, last='', cache=new Map(), step=0;
    while (Date.now()-t0<60000){
      while (step<plan.length && Date.now()-t0>=plan[step][1]){
        if(step===0 || reacted===0) give(plan[step][0]);
        step++;
      }
      await sleep(700);
      if (rpcSeen && Date.now()-t0>1500){
        if(!rpcImg){ dump('the image call answered without a picture'); B.fail('no picture in the answer'); return; }
        await sleep(1500); // let the page show its result buttons
        var text2='';
        var cb2=buttons().filter(function(b){ return /^copy text/i.test(b.label); })[0];
        if(cb2){ try{ cb2.el.click(); await sleep(700); text2=copied; }catch(x){ log('copy failed: '+x); } }
        else log('no copy button');
        var note='';
        if(!text2){ log('no text from the copy button'); note=dumpText('picture found, but no text', false); }
        B.result(rpcImg, text2||'', note);
        return;
      }
      var fresh=cands().filter(function(e){ return !base.has(e); });
      var results=[];
      for (var i=0;i<fresh.length;i++){
        var e=fresh[i];
        if(!cache.has(e)){ try { cache.set(e, await dataUrl(e)); } catch(x){ cache.set(e, null); log('cannot read a picture: '+x); } }
        var u=cache.get(e);
        if(u && u!==orig) results.push(u);
      }
      var net2=netImgs.filter(function(u){ return u!==orig; });
      var pick=net2.length?net2[net2.length-1]:(results.length?results[results.length-1]:null);
      var key=net2.length+':'+results.length+':'+(pick?pick.length:0);
      stable=(key===last && pick)?stable+1:0; last=key;
      var newBtns=buttons().filter(function(b){ return !baseLabels[b.label]; });
      var hasNew=newBtns.some(function(b){ return /download|copy|share/i.test(b.label); });
      if (pick && ((hasNew && stable>=2) || stable>=(net2.length?3:15))){
        var text='';
        var cb=newBtns.filter(function(b){ return /copy/i.test(b.label); })[0];
        if(cb){ try{ cb.el.click(); await sleep(500); text=copied; }catch(x){ log('copy failed: '+x); } }
        else log('no copy button; new buttons: '+newBtns.map(function(b){return b.label;}).join('|'));
        B.result(pick, text||'', '');
        return;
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
