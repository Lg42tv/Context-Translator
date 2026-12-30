package app.contexttranslator

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** The two sources of the Translation tab. */
const val SOURCE_GOOGLE = "google"
const val SOURCE_PROTON = "proton"

/**
 * Proton Translate (translate.proton.me) has no public page to read: the site is a script that encrypts the text in the
 * browser, so the app lets the page do its own work. One hidden WebView loads the site, a small driver script types the
 * text into the page's own box, picks the two languages in the page's own menus and reads the answer the page shows.
 *
 * The page is kept for a while between searches (loading it takes seconds) and thrown away after [IDLE_MS] without one.
 * The driver does not know the page's real markup, only what such pages look like (a text box, two language buttons that
 * open a list, an output block), so on any failure it writes what it saw to the Translation log.
 */
internal class ProtonRepository(private val app: Application) {
    companion object {
        const val SITE = "Proton Translate"
        const val URL = "https://translate.proton.me/"
        private const val LOAD_LIMIT_MS = 25_000L
        private const val RESULT_LIMIT_MS = 45_000L
        private const val STABLE_MS = 1_000L // the text stays the same this long: the page finished writing
        private const val POLL_MS = 300L
        private const val CONNECT_LIMIT_MS = 10_000L
        private const val IDLE_MS = 300_000L
    }

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var view: WebView? = null
    private var failure: String? = null
    private var lastSrc: String? = null
    private var lastTrg: String? = null
    private var dumped = false
    private var idleJob: Job? = null

    /** Loads the page ahead of the first search (while the user types or right after the chip is chosen), so that search does not wait for it. */
    fun warm() {
        if (warming) return
        warming = true
        scope.launch {
            try {
                mutex.withLock {
                    idleJob?.cancel()
                    try {
                        page()
                    } catch (e: Exception) {
                        // the search that follows reports the problem
                    }
                    armIdle()
                }
            } finally {
                warming = false
            }
        }
    }

    private var warming = false

    private fun armIdle() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_MS)
            mutex.withLock { drop() }
        }
    }

    /** The translation of [text] from [src] (a Google code or [GOOGLE_AUTO]) to [trg]. */
    suspend fun translate(src: String, trg: String, text: String): String = mutex.withLock {
        withContext(Dispatchers.Main) {
            idleJob?.cancel()
            try {
                run(src, trg, text)
            } finally {
                armIdle()
            }
        }
    }

    private fun drop() {
        view?.destroy()
        view = null
        lastSrc = null
        lastTrg = null
        dumped = false
    }

    private fun log(level: Char, text: String) = AppLog.add(AppLog.TRANSLATION, level, "proton: $text")

    private suspend fun run(src: String, trg: String, text: String): String {
        val wv = page()
        if (lastSrc != src) {
            pick(wv, "src", wanted(src))
            lastSrc = src
        }
        if (lastTrg != trg) {
            if (trg.startsWith(PROTON_CUSTOM_PREFIX)) custom(wv, "trg", trg.removePrefix(PROTON_CUSTOM_PREFIX)) else pick(wv, "trg", wanted(trg))
            lastTrg = trg
        }
        // Empty the box first, so the page drops its old answer; then remember every text block on the page.
        wv.js("__ct.put('')")
        delay(200)
        wv.js("__ct.base()")
        val put = wv.js("__ct.put(${JSONObject.quote(text)})")
        if (put != "ok") {
            log('W', "no text box: $put\n${wv.js("__ct.dump()")}")
            throw AppException(R.string.site_layout, SITE)
        }
        val start = System.currentTimeMillis()
        var last = ""
        var lastChange = start
        var how = ""
        while (true) {
            delay(POLL_MS)
            val now = System.currentTimeMillis()
            if (now - start > RESULT_LIMIT_MS) break
            if (wv.js("__ct.limit()") == "1") {
                // The page's own banner ("You've reached the translation limit for visitors"): it is not a translation.
                log('W', "the page shows its limit banner instead of a translation")
                drop() // the next search loads the page again
                throw AppException(R.string.proton_limit)
            }
            val o = JSONObject(wv.js("__ct.read()"))
            val t = o.optString("t")
            how = o.optString("how")
            if (t != last) {
                last = t
                lastChange = now
            }
            val quiet = now - lastChange
            // While the page still shows its working indicator the answer may be unfinished (but do not wait for it for ever).
            if (t.isNotEmpty() && quiet >= STABLE_MS && (quiet >= 4_000L || wv.js("__ct.working()") != "1")) {
                log('I', "result read after ${now - start} ms from $how")
                if (!dumped && AppLog.detailed) {
                    dumped = true
                    log('D', "page after the first translation\n${wv.js("__ct.dump()")}")
                }
                return t
            }
        }
        log('W', "no result within ${RESULT_LIMIT_MS / 1000} s (last read '$how')\n${wv.js("__ct.dump()")}")
        throw AppException(R.string.webview_blocked, SITE)
    }

    /** The names the site may show for [code]: ours, ours without the bracket, and for "Detect language" its variants. */
    private fun wanted(code: String): List<String> {
        if (code == GOOGLE_AUTO) return listOf("Detect language", "Auto detect", "Auto", "Detect")
        val n = googleLang(code).name
        return listOf(n, n.substringBefore(" (").trim()).distinct()
    }

    private suspend fun pick(wv: WebView, which: String, names: List<String>) {
        val r = wv.task("pick", JSONObject.quote(which), JSONArray(names).toString())
        log('I', "language $which ${names.first()}: $r")
        when {
            r.startsWith("ok") -> Unit
            r.startsWith("nolang") -> throw AppException(R.string.proton_no_language, names.first())
            else -> {
                log('W', "language $which ${names.first()} failed\n${wv.js("__ct.dump()")}")
                lastSrc = null
                lastTrg = null
                throw AppException(R.string.site_layout, SITE)
            }
        }
    }

    /**
     * The Custom target: the typed name goes into the search box of the page's "More languages" list and Enter is
     * pressed there, like a user would do on the site (what the site picks for it is its own business).
     */
    private suspend fun custom(wv: WebView, which: String, name: String) {
        val r = wv.task("custom", JSONObject.quote(which), JSONObject.quote(name))
        log('I', "custom language $which ${AppLog.quote(name)}: $r")
        when {
            r.startsWith("ok") -> Unit
            r.startsWith("nolang") -> throw AppException(R.string.proton_no_language, name)
            else -> {
                log('W', "custom language $which ${AppLog.quote(name)} failed\n${wv.js("__ct.dump()")}")
                lastSrc = null
                lastTrg = null
                throw AppException(R.string.site_layout, SITE)
            }
        }
    }

    /** Starts a driver function that waits inside the page and polls for its answer (evaluateJavascript cannot await). */
    private suspend fun WebView.task(fn: String, vararg args: String): String {
        val id = "t" + System.nanoTime()
        js("__ct.run('$id','$fn',[${args.joinToString(",")}])")
        val end = System.currentTimeMillis() + 15_000L
        while (System.currentTimeMillis() < end) {
            delay(150)
            val o = JSONObject(js("__ct.poll('$id')"))
            if (o.optBoolean("done")) return o.optString("r").ifEmpty { "fail:" + o.optString("err") }
        }
        return "fail:timeout"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun page(): WebView {
        view?.let { if (failure == null && it.js("(window.__ct&&__ct.ready())?'1':''") == "1") return it }
        drop()
        failure = null
        val density = app.resources.displayMetrics.density
        val w = (1280 * density).toInt()
        val h = (1600 * density).toInt()
        val wv = GhostWebView(app)
        view = wv
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.allowFileAccess = false
        wv.settings.userAgentString = ghostUa(app)
        wv.isFocusable = false
        wv.isFocusableInTouchMode = false
        wv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Not attached to a window: give it a real desktop-sized area, so the page lays itself out and runs its timers.
        wv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        wv.layout(0, 0, w, h)
        wv.onResume()
        wv.resumeTimers()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host.orEmpty()
                return !(host == "proton.me" || host.endsWith(".proton.me")) // never leave Proton's site
            }

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) failure = error.description.toString()
            }
        }
        val t0 = System.currentTimeMillis()
        wv.loadUrl(URL)
        while (System.currentTimeMillis() - t0 < LOAD_LIMIT_MS) {
            delay(250)
            failure?.let {
                drop()
                throw AppException(R.string.webview_error, SITE, it)
            }
            // Installed again on every round: the page may still replace its document while it loads (the driver then starts over).
            wv.js("window.__ctNames=window.__ctNames||${JSONArray(GOOGLE_LANGS.map { it.name })};$DRIVER_JS")
            if (wv.js("__ct.ready()?'1':''") == "1") {
                delay(400) // the page's own scripts finish wiring the box
                log('I', "page ready after ${System.currentTimeMillis() - t0} ms; welcome dialog: ${wv.js("__ct.prep()")}")
                // "Connecting…" is shown while the page sets up its private session: text typed before that is not translated.
                val c0 = System.currentTimeMillis()
                while (System.currentTimeMillis() - c0 < CONNECT_LIMIT_MS && wv.js("document.body.innerText.indexOf('Connecting')>=0?'1':''") == "1") delay(250)
                log('I', "connected after ${System.currentTimeMillis() - t0} ms")
                return wv
            }
        }
        log('W', "page did not show a text box within ${LOAD_LIMIT_MS / 1000} s\n${wv.js("__ct.dump()")}")
        drop()
        throw AppException(R.string.webview_blocked, SITE)
    }

    private class GhostWebView(c: Context) : WebView(c) {
        override fun onTouchEvent(event: MotionEvent?): Boolean = false
        override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false
    }

    private fun ghostUa(c: Context): String {
        val v = try {
            Regex("Chrome/([\\d.]+)").find(WebSettings.getDefaultUserAgent(c))?.groupValues?.get(1)
        } catch (e: Exception) {
            null
        }
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${v ?: "139.0.0.0"} Safari/537.36"
    }
}

/** Runs [code] in the page and returns its result as text ("" for null). */
private suspend fun WebView.js(code: String): String = suspendCancellableCoroutine { cont ->
    evaluateJavascript(code) { raw ->
        val s = try {
            when (val v = JSONTokener(raw ?: "null").nextValue()) {
                is String -> v
                JSONObject.NULL -> ""
                else -> v.toString()
            }
        } catch (e: Exception) {
            ""
        }
        if (cont.isActive) cont.resume(s)
    }
}

/**
 * The driver, installed once per page as window.__ct. No `$` and no template strings in here (it lives in a Kotlin raw
 * string). The page is not known: it looks for "the editable box" (source), "a read-only box or a text block that is
 * not the source" (output) and "buttons whose text is a language name" (the two language menus, in reading order).
 */
private const val DRIVER_JS = """
(function(){
if(window.__ct)return;
var ct=window.__ct={tasks:{},names:[],baseline:[]};
function norm(s){return(s||'').toLowerCase().replace(/[^\p{L}\p{N}]+/gu,' ').trim();}
ct.names=(window.__ctNames||[]).map(norm);
try{Object.defineProperty(document,'hidden',{get:function(){return false;},configurable:true});
Object.defineProperty(document,'visibilityState',{get:function(){return 'visible';},configurable:true});}catch(e){}
function vis(e){if(!e||!e.getBoundingClientRect)return false;var r=e.getBoundingClientRect();if(r.width<=0||r.height<=0)return false;var s=getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none';}
function txt(e){return(e.innerText||e.textContent||'').replace(/\s+/g,' ').trim();}
function all(sel,root){return [].slice.call((root||document).querySelectorAll(sel));}
function sleep(ms){return new Promise(function(r){setTimeout(r,ms);});}
function editable(e){return e.tagName==='TEXTAREA'?(!e.readOnly&&!e.disabled):e.isContentEditable;}
function boxes(){return all('textarea,[contenteditable=""],[contenteditable="true"],[role="textbox"]').filter(vis);}
function srcBox(){return boxes().filter(editable)[0]||null;}
function setVal(e,t){var p=e.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
Object.getOwnPropertyDescriptor(p,'value').set.call(e,t);
e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
function tap(e){['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(n){
var C=(n.indexOf('pointer')===0&&window.PointerEvent)?PointerEvent:MouseEvent;
e.dispatchEvent(new C(n,{bubbles:true,cancelable:true,view:window}));});}
function before(a,b){return !!(a.compareDocumentPosition(b)&Node.DOCUMENT_POSITION_FOLLOWING);}
function desc(e){return e.tagName.toLowerCase()+'.'+String(e.className||'').slice(0,90);}
function state(e){var s=[];['aria-selected','aria-pressed','aria-current','aria-checked','data-state'].forEach(function(k){var v=e.getAttribute(k);if(v!==null)s.push(k+'='+v);});
[].forEach.call(e.classList,function(c){if(/active|select|current|checked/i.test(c))s.push('.'+c);});return s.join(' ')||'no state attribute';}
/* The page (owner's copy of the buttons): a row of button.translate-languages__tab (aria-pressed true = chosen) for "from", then button.translate-languages__current (aria-label "Translate from: <name>", the same language as a drop-down), then button[aria-label="Translate from: More languages"]; the same again for "to". Only the More buttons are matched here, never the "current" ones. */
function groups(){
var tabs=all('button.translate-languages__tab').filter(vis);
var mf=all('button[aria-label="Translate from: More languages"]').filter(vis)[0]||null;
var mt=all('button[aria-label="Translate to: More languages"]').filter(vis)[0]||null;
return {src:tabs.filter(function(t){return mf&&before(t,mf);}),
trg:tabs.filter(function(t){return mf&&before(mf,t)&&(!mt||before(t,mt));}),moreSrc:mf,moreTrg:mt};}
ct.ready=function(){return !!srcBox();};
/* The visitor limit shows as a banner in the page ("You've reached the translation limit for visitors. Sign in or create a free account to keep going."). */
ct.limit=function(){return /reached the translation limit|limit for visitors/i.test(document.body.innerText||'')?'1':'';};
ct.prep=function(){
var b=all('button[aria-label="Close"]').filter(vis).filter(function(x){
var p=x.parentElement,sb=srcBox();
for(var i=0;i<8&&p;i++,p=p.parentElement){if(/Welcome to Proton Translate/.test(p.textContent||'')){return !(sb&&p.contains(sb));}}
return false;})[0];
if(b){tap(b);return 'closed';}return 'none';};
ct.put=function(t){var e=srcBox();if(!e)return 'no-input';e.focus();
if(e.tagName==='TEXTAREA'||e.tagName==='INPUT'){setVal(e,t);}
else{document.execCommand('selectAll',false,null);
if(!document.execCommand('insertText',false,t)){e.textContent=t;e.dispatchEvent(new InputEvent('input',{bubbles:true,data:t,inputType:'insertText'}));}}
return 'ok';};
/* The answer: the page's own class names for it are not known, so it is found as what is NEW on the page after typing. */
function blocks(){
var src=srcBox(),out=[],w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,null),n;
while((n=w.nextNode())){
if(!n.nodeValue.trim())continue;
var e=n.parentElement;if(!e||e.closest('script,style,noscript,textarea,button,select,option,[role="dialog"],dialog'))continue;
while(e.parentElement&&getComputedStyle(e).display.indexOf('inline')===0)e=e.parentElement;
if(out.indexOf(e)>=0||!vis(e)||(src&&e.contains(src)))continue;
out.push(e);}
return out;}
/* Seen in the owner's log: the answer is p.translate-text__output; while the page works, a hidden span.sr-only inside div.translate-text__working holds a status word ("loading") that the old heuristic returned as the translation. */
function outText(){return all('.translate-text__output').filter(vis).map(function(e){return (e.innerText||e.textContent||'').trim();}).filter(function(t){return t;}).join('\n');}
ct.working=function(){var w=document.querySelector('.translate-text__working');return w&&txt(w)?'1':'';};
ct.base=function(){ct.baseline=blocks().map(txt);ct.prev=outText();return ct.baseline.length;};
ct.read=function(){
var ot=outText();
if(ot&&ot!==ct.prev)return JSON.stringify({t:ot,how:'p.translate-text__output'});
var b=blocks().map(function(e){return {e:e,t:txt(e)};}).filter(function(x){
return x.t&&!x.e.closest('.translate-text__working,.sr-only')&&ct.baseline.indexOf(x.t)<0&&!/^(translating|connecting|detect)/i.test(x.t)&&!/^[\d\s\/.,:;%-]+$/.test(x.t)&&!/\d+\s*\/\s*\d+/.test(x.t);});
b=b.filter(function(x){return !b.some(function(y){return y.e!==x.e&&x.e.contains(y.e);});});
var g=[];
b.forEach(function(x){var p=x.e.parentElement,f=g.filter(function(q){return q.p===p;})[0];if(f){f.l.push(x);f.n+=x.t.length;}else g.push({p:p,l:[x],n:x.t.length});});
g.sort(function(a,c){return c.n-a.n;});
if(!g.length)return JSON.stringify({t:'',how:'nothing new'});
var best=g[0];
return JSON.stringify({t:best.l.map(function(x){return x.t;}).join('\n'),how:desc(best.l[0].e)+' (parent '+desc(best.p)+', '+b.length+' new)'});};
ct.pick=async function(which,wanted){
var w=wanted.map(norm),g=groups();
var tabs=which==='src'?g.src:g.trg,more=which==='src'?g.moreSrc:g.moreTrg;
if(!more)return 'fail:no "'+which+'" More languages button';
var hit=tabs.filter(function(t){return w.indexOf(norm(txt(t)))>=0;})[0];
if(hit){tap(hit);await sleep(500);return 'ok:tab '+txt(hit)+' ['+state(hit)+']';}
var sel='[role="option"],[role="menuitem"],[role="menuitemradio"],[role="listitem"],li,button,[role="button"],a,div,span';
var seen=all(sel).filter(vis);
tap(more);await sleep(800);
var inp=all('input[type="text"],input[type="search"],input:not([type])').filter(vis).filter(function(i){return i!==srcBox();})[0];
if(inp){inp.focus();setVal(inp,wanted[0]);await sleep(600);}
var cand=all(sel).filter(vis).filter(function(e){return seen.indexOf(e)<0&&e!==more;});
var ex=cand.filter(function(e){return w.indexOf(norm(txt(e)))>=0;});
ex=ex.filter(function(e){return !ex.some(function(o){return o!==e&&e.contains(o);});});
var o=ex.filter(function(e){return e.getAttribute('role')==='option';})[0]||ex[0];
if(!o){var p=cand.filter(function(e){var n=norm(txt(e));return n.indexOf(w[0])===0&&n.length<w[0].length+25;});
p=p.filter(function(e){return !p.some(function(x){return x!==e&&e.contains(x);});});o=p[0];}
if(!o){var list=cand.filter(function(e){return !e.querySelector('*')&&txt(e);}).slice(0,40).map(function(e){return desc(e)+':'+txt(e).slice(0,30);}).join(' | ');
return (cand.length>5?'nolang':'fail')+':no option '+wanted[0]+' among '+cand.length+' new elements: '+list;}
tap(o);await sleep(600);return 'ok:list '+txt(o)+' ['+desc(o)+']';};
/* The Custom target: type the name into the search field of the "More languages" list and press Enter there (the owner confirmed on the site that this makes the typed text the target). */
ct.custom=async function(which,text){
var g=groups(),more=which==='src'?g.moreSrc:g.moreTrg;
if(!more)return 'fail:no "'+which+'" More languages button';
var sel='[role="option"],[role="menuitem"],[role="menuitemradio"],[role="listitem"],li,button,[role="button"],a,div,span';
var seen=all(sel).filter(vis);
tap(more);await sleep(800);
var inp=all('input[type="text"],input[type="search"],input:not([type])').filter(vis).filter(function(i){return i!==srcBox();})[0];
if(!inp)return 'fail:no search field in the language list';
inp.focus();setVal(inp,text);await sleep(700);
['keydown','keypress','keyup'].forEach(function(n){inp.dispatchEvent(new KeyboardEvent(n,{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}));});
await sleep(800);
/* Seen on the real site: typing any name and pressing Enter makes it the target. Look for the sign (the "to" button or the pressed tab names it), but never fail here. */
var w=norm(text);
function shown(){
var cur=all('button[aria-label^="Translate '+(which==='src'?'from':'to')+':"]').filter(function(b){return !/More languages/.test(b.getAttribute('aria-label')||'');})
.some(function(b){return norm(b.getAttribute('aria-label')||'').indexOf(w)>=0||norm(txt(b)).indexOf(w)>=0;});
var tab=all('button.translate-languages__tab[aria-pressed="true"]').some(function(b){return norm(txt(b)).indexOf(w)>=0;});
return cur||tab;}
var how=shown()?'target shows the name':(!vis(inp)?'list closed':'no sign yet');
if(vis(inp)){
document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',code:'Escape',keyCode:27,which:27,bubbles:true}));
await sleep(500);
how+=vis(inp)?', list still open':', closed with Escape';
}
return 'ok:Enter, '+how;};
ct.run=function(id,fn,args){ct.tasks[id]={done:false};
Promise.resolve().then(function(){return ct[fn].apply(null,args);}).then(
function(r){ct.tasks[id]={done:true,r:String(r)};},function(e){ct.tasks[id]={done:true,err:String(e&&e.message||e)};});return 1;};
ct.poll=function(id){return JSON.stringify(ct.tasks[id]||{done:false});};
ct.dump=function(){
function d(e){var s='';['id','role','aria-label','data-testid','placeholder','name','type','aria-selected','aria-pressed','aria-expanded','class'].forEach(function(k){var v=e.getAttribute(k);if(v)s+=' '+k+'="'+String(v).slice(0,100)+'"';});
return e.tagName.toLowerCase()+s+' | '+txt(e).slice(0,40);}
var L=['url '+location.href,'title '+document.title,'boxes:'];
boxes().slice(0,6).forEach(function(e){L.push('  '+d(e)+(editable(e)?' [editable]':' [read-only]'));});
var g=groups();L.push('from tabs: '+g.src.map(txt).join(',')+' | to tabs: '+g.trg.map(txt).join(',')+' | more: '+!!g.moreSrc+'/'+!!g.moreTrg);
L.push('open lists and dialogs:');
all('[role="dialog"],[role="listbox"],[role="menu"],dialog,[class*="modal" i],[class*="dropdown" i],[class*="popover" i]').filter(vis).slice(0,4).forEach(function(e){L.push('  '+(e.outerHTML||'').slice(0,1800));});
L.push('new blocks: '+blocks().map(function(e){return desc(e)+':'+txt(e).slice(0,40);}).filter(function(x,i){return ct.baseline.indexOf(x.split(':').slice(1).join(':'))<0;}).slice(0,15).join(' | '));
L.push('read: '+ct.read());
L.push('body: '+txt(document.body).slice(0,500));
return L.join('\n');};
})();
"""
