package com.ultron.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.ultron.ai.UltronPrefs.elevenKey
import com.ultron.ai.UltronPrefs.elevenVoiceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

class UltronVoice(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var mediaPlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient()

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setPitch(0.72f)
                tts?.setSpeechRate(0.95f)
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                ttsReady = true
            }
        }
    }

    fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit) {
        val eKey = context.elevenKey
        val vId = context.elevenVoiceId
        if (eKey.isNotBlank() && vId.isNotBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                val success = speakElevenLabs(text, eKey, vId, onStart, onDone)
                if (!success) {
                    mainHandler.post { speakLocalTts(text, onStart, onDone) }
                }
            }
        } else {
            mainHandler.post { speakLocalTts(text, onStart, onDone) }
        }
    }

    private fun speakElevenLabs(
        text: String,
        apiKey: String,
        voiceId: String,
        onStart: () -> Unit,
        onDone: () -> Unit
    ): Boolean {
        return try {
            val payload = JSONObject().apply {
                put("text", text)
                put("model_id", "eleven_multilingual_v2")
            }
            val req = Request.Builder()
                .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
                .addHeader("xi-api-key", apiKey)
                .addHeader("Accept", "audio/mpeg")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val bytes = resp.body?.bytes() ?: return false
                val outFile = File(context.cacheDir, "ultron_reply.mp3")
                outFile.writeBytes(bytes)

                mainHandler.post {
                    try {
                        mediaPlayer?.release()
                        mediaPlayer = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            setDataSource(outFile.absolutePath)
                            setOnPreparedListener {
                                onStart()
                                it.start()
                            }
                            setOnCompletionListener {
                                onDone()
                            }
                            setOnErrorListener { _, _, _ ->
                                onDone()
                                true
                            }
                            prepareAsync()
                        }
                    } catch (e: Exception) {
                        onDone()
                    }
                }
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun speakLocalTts(text: String, onStart: () -> Unit, onDone: () -> Unit) {
        if (!ttsReady) {
            onDone()
            return
        }
        val uid = UUID.randomUUID().toString()
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post { onStart() }
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post { onDone() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post { onDone() }
            }
        })
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, uid)
    }

    fun release() {
        mediaPlayer?.release()
        mediaPlayer = null
        tts?.stop()
        tts?.shutdown()
    }
}
