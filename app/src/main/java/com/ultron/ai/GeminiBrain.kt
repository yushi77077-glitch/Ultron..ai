package com.ultron.ai

import android.content.Context
import com.ultron.ai.UltronPrefs.geminiKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class GeminiBrain(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val history = mutableListOf<Pair<String, String>>()

    suspend fun ask(userText: String): String = withContext(Dispatchers.IO) {
        val apiKey = context.geminiKey
        if (apiKey.isBlank()) {
            return@withContext "My neural core needs a Gemini API key. Open the Ultron app and paste your key from Google AI Studio."
        }

        val lower = userText.lowercase(Locale.getDefault())
        if (lower.startsWith("remember ") || lower.contains("remember that") || lower.contains("yaad rakh")) {
            UltronPrefs.addMemory(context, userText)
        }

        val memories = UltronPrefs.getMemories(context)
        val memoryBlock = if (memories.isEmpty()) "None yet." else memories.joinToString("; ")
        val now = SimpleDateFormat("EEEE, dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date())

        val systemInstruction = """
            You are Ultron, a sharp, loyal, commanding personal voice AI assistant running natively on the user's Android phone.
            Current time: $now.
            Long-term memory about the user: $memoryBlock.
            Rules:
            - Respond in crisp, natural spoken sentences (1 to 3 short sentences max) because your response is read aloud through speakers or earphones.
            - Never use markdown, bullet points, asterisks, or emojis.
            - Match the user's language (English, Hindi, or Hinglish).
        """.trimIndent()

        val contents = JSONArray()
        history.takeLast(6).forEach { (role, msg) ->
            contents.put(
                JSONObject().put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", msg)))
            )
        }
        contents.put(
            JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userText)))
        )

        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            )
            put("contents", contents)
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent"
        val req = Request.Builder()
            .url(url)
            .addHeader("X-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext "Neural link returned error ${resp.code}. Check your Gemini API key."
                }
                val json = JSONObject(body)
                val reply = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim()
                    .orEmpty()

                val cleanReply = reply.replace("*", "").replace("#", "").ifBlank {
                    "I received an empty signal. Say that again."
                }
                history.add("user" to userText)
                history.add("model" to cleanReply)
                cleanReply
            }
        } catch (e: Exception) {
            "Connection interrupted. I am standing by."
        }
    }
}
