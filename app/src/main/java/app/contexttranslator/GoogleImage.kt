package app.contexttranslator

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** The translated picture Google made, and the text it found in it (null when the page gave none). */
class ImageTranslation(val bytes: ByteArray, val mime: String, val text: String?, val note: String? = null)

/** Google gave no translated picture. [diagnostic] is the log of the direct request (page, tokens, answers), if known. */
class ImageFailure(message: String, val diagnostic: String?) : IOException(message)

/**
 * The backend of the Images tab. Google's image translation has no public API; the app sends the page's own call
 * (batchexecute rpc `WqWDPb`) directly: the start page gives the `f.sid` and `bl` values, then the picture is posted
 * and the answer holds the translated picture and its text (see [direct]). A consent page or an "unusual traffic"
 * check raises [ChallengeException], so the tab offers "Verify in browser". The hidden-WebView fallback that used to
 * run when this gave nothing was removed on request.
 */
class GoogleImageTranslator(private val appContext: Context) {

    suspend fun translate(uri: Uri, src: String, trg: String, hl: String): ImageTranslation {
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
        // A clean answer that holds only the uploaded picture again: Google found no text to translate.
        val why = if (echo[0]) "unchanged: Google returned the picture without a translation" else "no translation"
        throw ImageFailure(why, "DIRECT REQUEST:\n$log")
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
     * time and not at another). Returns null when it gave no translation ([echo] says whether the answer was such an
     * echo); [translate] then fails. What happened is written to [log].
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
        private const val MAX_BYTES = 10_000_000 // Google's limit is 10 485 760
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
