package com.ultron.ai

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.method.ScrollingMovementMethod
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ultron.ai.UltronPrefs.elevenKey
import com.ultron.ai.UltronPrefs.elevenVoiceId
import com.ultron.ai.UltronPrefs.geminiKey
import com.ultron.ai.UltronPrefs.requireWakeWord
import com.ultron.ai.UltronPrefs.speechLang

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvCoreLabel: TextView
    private lateinit var tvLog: TextView
    private lateinit var ultronCore: View
    private lateinit var btnToggleDaemon: Button
    private lateinit var btnBatteryOpt: Button
    private lateinit var cbWakeWord: CheckBox
    private lateinit var etGeminiKey: EditText
    private lateinit var etElevenKey: EditText
    private lateinit var etVoiceId: EditText
    private lateinit var etLang: EditText
    private lateinit var btnSaveConfig: Button

    private var pulseAnim: ObjectAnimator? = null

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micOk) {
            startDaemon()
        } else {
            Toast.makeText(this, "Microphone permission is required for Ultron.", Toast.LENGTH_LONG).show()
        }
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(UltronDaemonService.EXTRA_STATE)
            val logLine = intent?.getStringExtra(UltronDaemonService.EXTRA_LOG)
            if (!state.isNullOrBlank()) {
                tvStatus.text = "STATUS: $state"
            }
            if (!logLine.isNullOrBlank()) {
                tvLog.append("\n$logLine")
            }
            refreshDaemonUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvCoreLabel = findViewById(R.id.tvCoreLabel)
        tvLog = findViewById(R.id.tvLog)
        ultronCore = findViewById(R.id.ultronCore)
        btnToggleDaemon = findViewById(R.id.btnToggleDaemon)
        btnBatteryOpt = findViewById(R.id.btnBatteryOpt)
        cbWakeWord = findViewById(R.id.cbWakeWord)
        etGeminiKey = findViewById(R.id.etGeminiKey)
        etElevenKey = findViewById(R.id.etElevenKey)
        etVoiceId = findViewById(R.id.etVoiceId)
        etLang = findViewById(R.id.etLang)
        btnSaveConfig = findViewById(R.id.btnSaveConfig)

        tvLog.movementMethod = ScrollingMovementMethod()

        etGeminiKey.setText(geminiKey)
        etElevenKey.setText(elevenKey)
        etVoiceId.setText(elevenVoiceId)
        etLang.setText(speechLang)
        cbWakeWord.isChecked = requireWakeWord

        cbWakeWord.setOnCheckedChangeListener { _, isChecked ->
            requireWakeWord = isChecked
        }

        btnSaveConfig.setOnClickListener {
            geminiKey = etGeminiKey.text.toString()
            elevenKey = etElevenKey.text.toString()
            elevenVoiceId = etVoiceId.text.toString()
            speechLang = etLang.text.toString()
            Toast.makeText(this, "Ultron configuration saved.", Toast.LENGTH_SHORT).show()
        }

        val toggleClick = View.OnClickListener {
            if (UltronDaemonService.isRunning) {
                stopDaemon()
            } else {
                requestPermissionsAndStart()
            }
        }
        btnToggleDaemon.setOnClickListener(toggleClick)
        ultronCore.setOnClickListener(toggleClick)

        btnBatteryOpt.setOnClickListener {
            requestBatteryExemption()
        }

        setupPulseAnimation()
        refreshDaemonUi()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(UltronDaemonService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(statusReceiver, filter)
        }
        refreshDaemonUi()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(statusReceiver)
    }

    private fun requestPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permLauncher.launch(needed.toTypedArray())
        } else {
            startDaemon()
        }
    }

    private fun startDaemon() {
        val intent = Intent(this, UltronDaemonService::class.java)
        ContextCompat.startForegroundService(this, intent)
        refreshDaemonUi()
    }

    private fun stopDaemon() {
        val intent = Intent(this, UltronDaemonService::class.java)
        stopService(intent)
        refreshDaemonUi()
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } else {
            Toast.makeText(this, "Battery optimization already disabled for Ultron.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupPulseAnimation() {
        pulseAnim = ObjectAnimator.ofPropertyValuesHolder(
            ultronCore,
            PropertyValuesHolder.ofFloat("scaleX", 1f, 1.12f),
            PropertyValuesHolder.ofFloat("scaleY", 1f, 1.12f)
        ).apply {
            duration = 950
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
        }
    }

    private fun refreshDaemonUi() {
        if (UltronDaemonService.isRunning) {
            btnToggleDaemon.text = "STOP DAEMON"
            tvCoreLabel.text = "ACTIVE\nTAP STOP"
            if (pulseAnim?.isRunning != true) pulseAnim?.start()
        } else {
            btnToggleDaemon.text = "START DAEMON"
            tvCoreLabel.text = "TAP TO\nSTART"
            pulseAnim?.cancel()
            ultronCore.scaleX = 1f
            ultronCore.scaleY = 1f
        }
    }
}
