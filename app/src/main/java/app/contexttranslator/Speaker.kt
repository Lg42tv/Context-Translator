package app.contexttranslator

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Voice names used by the Reverso Context website (languages.voice_codes in its own JS). */
private val ONLINE_VOICES = mapOf(
    "ar" to "Mehdi22k",
    "de" to "Klaus22k",
    "en" to "Laura22k",
    "es" to "Maria22k",
    "fr" to "Bruno22k",
    "he" to "he-IL-AvriNeural",
    "it" to "Chiara22k",
    "ja" to "Sakura22k",
    "ko" to "Minji22k",
    "nl" to "Femke22k",
    "pl" to "Ania22k",
    "pt" to "Isabel22k",
    "ro" to "ro-RO-EmilNeural",
    "ru" to "Alyona22k",
    "sv" to "Elin22k",
    "tr" to "Ipek22k",
    "uk" to "uk-UA-PolinaNeural",
    "zh" to "Lulu22k",
    // No online voice on the site for: ca, da, th, vi -> phone voice is used.
)

const val ACCENT_US = "us"
const val ACCENT_UK = "uk"

/** Voice for a language; English has two (the site's en-US = Laura22k, en-UK = Rachel22k). */
private fun voiceFor(code: String, accent: String): String? =
    if (code == "en" && accent == ACCENT_UK) "Rachel22k" else ONLINE_VOICES[code]

private const val VOICE_URL = "https://voice.reverso.net/RestPronunciation.svc"
private const val UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"

/**
 * Pronunciation. Online = Reverso's own audio (same request the website makes, cached on disk).
 * Local = the phone's built-in text-to-speech. Online falls back to local if it fails.
 */
class Speaker(context: Context) {
    private val appContext = context.applicationContext
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(appContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private var player: MediaPlayer? = null

    suspend fun speak(text: String, lang: Lang, online: Boolean, accent: String) {
        if (text.isBlank()) return
        stop()
        val voice = voiceFor(lang.code, accent)
        if (online && voice != null) {
            try {
                val file = fetchAudio(text, voice, lang.code)
                play(file)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(appContext.getString(R.string.voice_online_unavailable))
            }
        }
        speakLocal(text, lang, accent)
    }

    /**
     * Google Translate's own voice for [text] in the Google language [code] (the request its page makes for the speaker
     * button). Long text is read in pieces of at most 200 characters, one after the other. Falls back to the phone's
     * voice for [fallback] when Google gives no audio.
     */
    suspend fun speakGoogle(text: String, code: String, fallback: Lang) {
        if (text.isBlank()) return
        stop()
        try {
            val files = fetchGoogleAudio(text, code)
            playList(files)
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(appContext.getString(R.string.voice_online_unavailable))
        }
        speakLocal(text, fallback, ACCENT_US)
    }

    private suspend fun fetchGoogleAudio(text: String, code: String): List<File> =
        withContext(Dispatchers.IO) {
            val dir = File(appContext.cacheDir, "voice").apply { mkdirs() }
            val files = ArrayList<File>()
            for (chunk in ttsChunks(text)) {
                val file = File(dir, sha1("google|$code|$chunk") + ".mp3")
                if (file.exists() && file.length() > 0) {
                    file.setLastModified(System.currentTimeMillis())
                } else {
                    val url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob" +
                        "&tl=" + java.net.URLEncoder.encode(code, "UTF-8") +
                        "&q=" + java.net.URLEncoder.encode(chunk, "UTF-8")
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", UA)
                        .header("Referer", "https://translate.google.com/")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val bytes = resp.body?.bytes() ?: throw IOException("Empty response")
                        if (bytes.size < 200 || bytes[0] == '{'.code.toByte() || bytes[0] == '<'.code.toByte()) {
                            throw IOException("No audio returned")
                        }
                        file.writeBytes(bytes)
                    }
                }
                files.add(file)
            }
            if (files.isEmpty()) throw IOException("No text")
            trimCache(dir)
            files
        }

    /** [text] cut into pieces of at most [max] characters, at a sentence end or a space where possible (at most 6 pieces). */
    private fun ttsChunks(text: String, max: Int = 200): List<String> {
        val out = ArrayList<String>()
        var rest = text.trim()
        while (rest.isNotEmpty() && out.size < 6) {
            if (rest.length <= max) {
                out.add(rest)
                break
            }
            var cut = rest.lastIndexOfAny(charArrayOf('.', '!', '?', '\n', '。', '！', '？'), max - 1)
            if (cut < max / 2) cut = rest.lastIndexOf(' ', max - 1)
            if (cut < max / 2) cut = max - 1
            if (Character.isHighSurrogate(rest[cut])) cut--
            out.add(rest.substring(0, cut + 1).trim())
            rest = rest.substring(cut + 1).trim()
        }
        return out.filter { it.isNotEmpty() }
    }

    // ---------- online ----------

    private suspend fun fetchAudio(text: String, voice: String, langCode: String): File =
        withContext(Dispatchers.IO) {
            var t = text.trim()
            // Same limit as the website: cut at the first space after 180 characters.
            if (t.length > 180) {
                val pos = t.indexOf(' ', 180)
                if (pos != -1) t = t.substring(0, pos)
            }

            val dir = File(appContext.cacheDir, "voice").apply { mkdirs() }
            val file = File(dir, sha1("$voice|$t") + ".mp3")
            if (file.exists() && file.length() > 0) {
                file.setLastModified(System.currentTimeMillis())
                return@withContext file
            }

            val b64 = Base64.encodeToString(t.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val speed = if (langCode == "en") "100" else "80"
            val url = "$VOICE_URL/v1/output=json/GetVoiceStream/voiceName=$voice" +
                "?voiceSpeed=$speed&inputText=$b64"

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "https://context.reverso.net/")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val bytes = resp.body?.bytes() ?: throw IOException("Empty response")
                // An error comes back as JSON/HTML text, real audio never starts with these.
                if (bytes.size < 500 || bytes[0] == '{'.code.toByte() || bytes[0] == '<'.code.toByte()) {
                    throw IOException("No audio returned")
                }
                file.writeBytes(bytes)
            }
            trimCache(dir)
            file
        }

    private fun play(file: File) = playList(listOf(file))

    /** Plays the files one after the other. */
    private fun playList(files: List<File>) {
        releasePlayer()
        playNext(files, 0)
    }

    private fun playNext(files: List<File>, index: Int) {
        if (index >= files.size) return
        val file = files[index]
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener { m ->
                m.release()
                if (player === m) {
                    player = null
                    playNext(files, index + 1)
                }
            }
            mp.setOnErrorListener { m, _, _ ->
                file.delete() // don't keep a broken cached file
                m.release()
                if (player === m) player = null
                true
            }
            player = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            mp.release()
            player = null
            throw e
        }
    }

    private fun releasePlayer() {
        player?.let {
            try {
                it.stop()
            } catch (e: Exception) {
                // not started yet
            }
            it.release()
        }
        player = null
    }

    private fun trimCache(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size <= 200) return
        files.sortedBy { it.lastModified() }.take(files.size - 150).forEach { it.delete() }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    // ---------- local ----------

    private fun speakLocal(text: String, lang: Lang, accent: String) {
        if (!ready) {
            toast(appContext.getString(R.string.voice_not_ready))
            return
        }
        val tag = if (lang.code == "en") (if (accent == ACCENT_UK) "en-GB" else "en-US") else lang.code
        val res = tts.setLanguage(Locale.forLanguageTag(tag))
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast(appContext.getString(R.string.voice_missing, appContext.langLabel(lang.code, lang.name)))
            return
        }
        tts.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "ctx")
    }

    fun stop() {
        releasePlayer()
        tts.stop()
    }

    fun shutdown() {
        releasePlayer()
        tts.stop()
        tts.shutdown()
    }

    private fun toast(msg: String) = Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
}
