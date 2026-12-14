package com.example.contextlite

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var srcCode: String
        get() = sp.getString("src", "en") ?: "en"
        set(v) {
            sp.edit().putString("src", v).apply()
        }

    var trgCode: String
        get() = sp.getString("trg", "fr") ?: "fr"
        set(v) {
            sp.edit().putString("trg", v).apply()
        }

    /** true = Reverso's own voices (default), false = phone text-to-speech */
    var onlineVoice: Boolean
        get() = sp.getBoolean("online_voice", true)
        set(v) {
            sp.edit().putBoolean("online_voice", v).apply()
        }
}
