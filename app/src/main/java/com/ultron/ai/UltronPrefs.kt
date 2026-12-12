package com.ultron.ai

import android.content.Context
import org.json.JSONArray

object UltronPrefs {
    private const val PREF_NAME = "ultron_ai_prefs"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    var Context.geminiKey: String
        get() = prefs(this).getString("gemini_key", "") ?: ""
        set(value) = prefs(this).edit().putString("gemini_key", value.trim()).apply()

    var Context.elevenKey: String
        get() = prefs(this).getString("eleven_key", "") ?: ""
        set(value) = prefs(this).edit().putString("eleven_key", value.trim()).apply()

    var Context.elevenVoiceId: String
        get() = prefs(this).getString("eleven_voice_id", "pNInz6obpgDQGcFmaJgB") ?: "pNInz6obpgDQGcFmaJgB"
        set(value) = prefs(this).edit().putString("eleven_voice_id", value.trim()).apply()

    var Context.speechLang: String
        get() = prefs(this).getString("speech_lang", "en-IN") ?: "en-IN"
        set(value) = prefs(this).edit().putString("speech_lang", value.trim().ifEmpty { "en-IN" }).apply()

    var Context.requireWakeWord: Boolean
        get() = prefs(this).getBoolean("require_wake_word", false)
        set(value) = prefs(this).edit().putBoolean("require_wake_word", value).apply()

    fun getMemories(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString("memories", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) list.add(arr.getString(i))
        return list
    }

    fun addMemory(ctx: Context, fact: String) {
        val list = getMemories(ctx)
        if (!list.contains(fact)) {
            list.add(fact)
            val arr = JSONArray()
            list.takeLast(30).forEach { arr.put(it) }
            prefs(ctx).edit().putString("memories", arr.toString()).apply()
        }
    }
}
