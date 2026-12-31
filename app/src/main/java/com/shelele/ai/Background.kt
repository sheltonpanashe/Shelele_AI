package com.shelele.ai

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

const val DEFAULT_CHARGE = "Thank you for charging your Pop 10. I'm ready whenever you need me."

/** Lives inside the notification listener, which Android keeps running. */
class Charger(private val context: Context) : BroadcastReceiver() {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lastSpoke = -60_000L

    fun start() {
        tts = TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }
        context.registerReceiver(this, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        })
    }

    fun stop() {
        runCatching { context.unregisterReceiver(this) }
        tts?.shutdown()
        tts = null
    }

    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_POWER_DISCONNECTED) {
            MessageService.log(context, "Charger disconnected")
            return
        }
        MessageService.log(context, "Charger connected")
        val prefs = context.getSharedPreferences("shelele", Context.MODE_PRIVATE)
        val now = SystemClock.elapsedRealtime()
        val engine = tts ?: return
        if (!prefs.getBoolean("charge", true) || !ready || now - lastSpoke < 30_000) return
        lastSpoke = now
        val name = prefs.getString("voice", "")
        runCatching { engine.voices?.firstOrNull { it.name == name }?.let { engine.voice = it } }
        val text = prefs.getString("chargeText", "").orEmpty().ifBlank { DEFAULT_CHARGE }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "charge")
    }
}

/** Offline Vosk wake-word foreground service. Screen-off listening is user-configurable. */
class WakeService : Service(), RecognitionListener {
    companion object {
        private var instance: WakeService? = null
        private var paused = false
        var status = "off"

        fun pause(value: Boolean) {
            paused = value
            instance?.update()
        }

        fun sync(context: Context) {
            val on = context.getSharedPreferences("shelele", Context.MODE_PRIVATE).getBoolean("wake", false)
            val intent = Intent(context, WakeService::class.java)
            if (on && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                runCatching { context.startForegroundService(intent) }
                    .onFailure { status = "could not start: ${it.message}" }
            } else {
                context.stopService(intent)
                status = if (on) "needs microphone permission" else "off"
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var speech: SpeechService? = null
    private var recognizer: Recognizer? = null
    private var loading = false
    private val resume = Runnable { listen() }
    private var heardText = ""
    private var pending = false
    private val decide = Runnable { act() }
    // Restarts the microphone if something else stopped it.
    private val watch: Runnable = object : Runnable {
        override fun run() {
            if (!paused && speech == null) listen()
            main.postDelayed(this, 15_000)
        }
    }

    // Sleeps the microphone when the screen is off, unless charging or the user chose otherwise.
    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = update()
    }

    private fun mayListen(): Boolean =
        getSharedPreferences("shelele", Context.MODE_PRIVATE).getBoolean("screenOff", true) ||
            getSystemService(android.os.PowerManager::class.java).isInteractive ||
            getSystemService(android.os.BatteryManager::class.java).isCharging

    override fun onCreate() {
        super.onCreate()
        registerReceiver(power, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(android.os.BatteryManager.ACTION_CHARGING)
            addAction(android.os.BatteryManager.ACTION_DISCHARGING)
        })
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("wake", "Voice wake-up", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "wake")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Shelele is listening for \"Shelton\"")
            .setOngoing(true)
            .setContentIntent(openApp())
            .build()
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(1, note)
        }
        if (started.isFailure) {
            status = "could not start: open the app again"
            runCatching {
                getSystemService(NotificationManager::class.java).notify(2, Notification.Builder(this, "wake")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("Tap to start Shelele listening")
                    .setContentIntent(openApp()).setAutoCancel(true).build())
            }
            stopSelf()
        } else if (model == null && !loading) {
            loading = true
            status = "loading"
            StorageService.unpack(this, "model-en-us", "model",
                { loaded -> model = loaded; loading = false; update() },
                { e -> loading = false; status = "model failed: ${e.message}" })
        }
        main.removeCallbacks(watch)
        if (started.isSuccess) main.postDelayed(watch, 15_000)
        return START_STICKY
    }

    private fun openApp() = android.app.PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)

    private fun update() {
        main.removeCallbacks(resume)
        if (paused || !mayListen()) {
            release()
            if (!paused) status = "sleeping (screen off)"
        } else main.postDelayed(resume, 200)
    }

    private fun listen() {
        val m = model ?: return
        if (paused || speech != null || instance !== this) return
        if (!mayListen()) { status = "sleeping (screen off)"; return }
        runCatching {
            val r = Recognizer(m, 16000f, "[\"shelton\", \"hey shelton\", \"shelton close\", \"hey shelton close\", " +
                "\"shelton go home\", \"hey shelton go home\", \"close\", \"go home\", \"[unk]\"]")
            recognizer = r
            val service = SpeechService(r, 16000f)
            speech = service
            service.startListening(this)
            status = "listening"
        }.onFailure { status = "microphone error: ${it.message}" }
    }

    private fun release() {
        pending = false
        main.removeCallbacks(decide)
        speech?.stop()
        speech?.shutdown()
        speech = null
        recognizer?.close()
        recognizer = null
        if (model != null) status = "paused"
    }

    override fun onResult(hypothesis: String?) {
        detect(hypothesis, "text")
    }

    private fun detect(hypothesis: String?, key: String) {
        if (speech == null) return
        val heard = runCatching { JSONObject(hypothesis ?: "{}").optString(key) }.getOrDefault("")
        val strict = getSharedPreferences("shelele", Context.MODE_PRIVATE).getBoolean("strict", false)
        if (paused) return
        if (pending) {
            if (heard.isNotBlank()) heardText = heard
            if (isHome(heardText)) act()
            return
        }
        if (!heard.contains(if (strict) "hey shelton" else "shelton")) return
        pending = true
        heardText = heard
        // Wait a moment in case "close ..." follows the name.
        main.postDelayed(decide, if (isHome(heard)) 0L else 800L)
    }

    private fun isHome(text: String) = text.contains("close") || text.contains("go home")

    private fun act() {
        if (!pending) return
        val home = isHome(heardText)
        release()
        // Both of these need "Display over other apps" when another app is on screen.
        runCatching {
            startActivity(if (home) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            else Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("wake", true))
        }
        // If the app did not open, start listening again.
        main.postDelayed(resume, if (home) 1500L else 5000L)
    }

    override fun onPartialResult(hypothesis: String?) { detect(hypothesis, "partial") }
    override fun onFinalResult(hypothesis: String?) {}
    override fun onTimeout() {}
    override fun onError(exception: Exception?) {
        release()
        status = "microphone error: ${exception?.message}"
        main.postDelayed(resume, 5000)
    }

    override fun onDestroy() {
        instance = null
        runCatching { unregisterReceiver(power) }
        main.removeCallbacks(resume)
        main.removeCallbacks(watch)
        release()
        model?.close()
        model = null
        status = "off"
        super.onDestroy()
    }
}
