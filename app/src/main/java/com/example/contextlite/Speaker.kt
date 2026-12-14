package com.example.contextlite

import android.content.Context
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.util.Locale

/** Pronunciation using the phone's built-in text-to-speech (no extra library, works offline). */
class Speaker(context: Context) {
    private val appContext = context.applicationContext
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(appContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }

    fun speak(text: String, lang: Lang) {
        if (text.isBlank()) return
        if (!ready) {
            toast("Voice engine is not ready yet")
            return
        }
        val res = tts.setLanguage(Locale.forLanguageTag(lang.code))
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast("No ${lang.name} voice installed (Settings > Text-to-speech)")
            return
        }
        tts.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "ctx")
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }

    private fun toast(msg: String) = Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
}
