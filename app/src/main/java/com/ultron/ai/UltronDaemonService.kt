package com.ultron.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ultron.ai.UltronPrefs.requireWakeWord
import com.ultron.ai.UltronPrefs.speechLang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class UltronDaemonService : Service() {

    companion object {
        const val CHANNEL_ID = "ultron_daemon_channel"
        const val NOTIF_ID = 7001
        const val ACTION_STOP = "com.ultron.ai.ACTION_STOP"
        const val ACTION_STATUS = "com.ultron.ai.ACTION_STATUS"
        const val EXTRA_STATE = "state"
        const val EXTRA_LOG = "log"

        @Volatile
        var isRunning: Boolean = false
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var wakeLock: PowerManager.WakeLock? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var brain: GeminiBrain
    private lateinit var voice: UltronVoice

    private var isSpeaking = false
    private var isThinking = false

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        brain = GeminiBrain(this)
        voice = UltronVoice(this)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UltronAI::LockedScreenListener").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Listening continuously (Lock-screen active)")
        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        )

        emitStatus("LISTENING (LOCK-SCREEN READY)", "Daemon online. Microphone locked onto voice channel.")
        startListeningLoop()
        return START_STICKY
    }

    private fun startListeningLoop() {
        mainHandler.post {
            if (!isRunning || isSpeaking || isThinking) return@post

            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            emitStatus("LISTENING (LOCK-SCREEN READY)", null)
                        }

                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}

                        override fun onError(error: Int) {
                            if (!isRunning || isSpeaking || isThinking) return
                            val delayMs = when (error) {
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 350L
                                else -> 700L
                            }
                            scheduleRestart(delayMs)
                        }

                        override fun onResults(results: Bundle?) {
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val heard = matches?.firstOrNull()?.trim().orEmpty()
                            if (heard.isNotEmpty()) {
                                handleTranscript(heard)
                            } else {
                                scheduleRestart(300L)
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }

                val recogIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }

                speechRecognizer?.startListening(recogIntent)
            } catch (e: Exception) {
                scheduleRestart(1200L)
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (isRunning && !isSpeaking && !isThinking) {
                startListeningLoop()
            }
        }, delayMs)
    }

    private fun handleTranscript(rawText: String) {
        val wakeRequired = requireWakeWord
        val lower = rawText.lowercase(Locale.getDefault())

        val query = if (wakeRequired) {
            val wakeIdx = when {
                lower.contains("hey ultron") -> lower.indexOf("hey ultron") + "hey ultron".length
                lower.contains("ultron") -> lower.indexOf("ultron") + "ultron".length
                else -> -1
            }
            if (wakeIdx == -1) {
                scheduleRestart(300L)
                return
            }
            rawText.substring(wakeIdx).trim().ifEmpty { "Hello Ultron" }
        } else {
            rawText
        }

        isThinking = true
        speechRecognizer?.stopListening()
        updateNotification("Thinking: $query")
        emitStatus("THINKING...", "You: $query")

        serviceScope.launch {
            val reply = brain.ask(query)
            isThinking = false
            isSpeaking = true
            updateNotification("Ultron: $reply")
            emitStatus("SPEAKING", "Ultron: $reply")

            voice.speak(
                text = reply,
                onStart = { isSpeaking = true },
                onDone = {
                    isSpeaking = false
                    updateNotification("Listening continuously (Lock-screen active)")
                    emitStatus("LISTENING (LOCK-SCREEN READY)", null)
                    scheduleRestart(350L)
                }
            )
        }
    }

    private fun emitStatus(state: String, logLine: String?) {
        val intent = Intent(ACTION_STATUS).apply {
            setPackage(packageName)
            putExtra(EXTRA_STATE, state)
            if (logLine != null) putExtra(EXTRA_LOG, logLine)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ultron Always-On Voice Daemon",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(content: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, UltronDaemonService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ULTRON AI — ACTIVE")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "STOP ULTRON", stopIntent)
            .build()
    }

    private fun updateNotification(content: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(content))
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        voice.release()
        serviceScope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        emitStatus("STANDBY", "Daemon stopped.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
