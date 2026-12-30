package com.shelele.ai

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }
data class Line(val fromUser: Boolean, val text: String)

class Assistant(private val activity: ComponentActivity) {
    private val modeState = mutableStateOf(Mode.IDLE)
    var mode: Mode
        get() = modeState.value
        set(value) {
            modeState.value = value
            WakeService.pause(value != Mode.IDLE)
        }
    var online by mutableStateOf("Online AI: not set up (tap Settings)")
    var error by mutableStateOf("")
    val chat = mutableStateListOf<Line>()

    private val prefs = activity.getSharedPreferences("shelele", Context.MODE_PRIVATE)
    val serverUrl get() = prefs.getString("url", "") ?: ""
    val appToken get() = prefs.getString("token", "") ?: ""

    private val history = mutableListOf<Pair<String, String>>()
    private var recognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private var conversation = false
    private var turn = 0

    private var pendingWake = false

    private val tts: TextToSpeech = TextToSpeech(activity) {
        ttsReady = it == TextToSpeech.SUCCESS
        if (pendingWake) { pendingWake = false; wake() }
    }

    /** Called after the wake word: listen straight away. */
    fun wake() {
        if (!ttsReady) { pendingWake = true; return }
        stop()
        conversation = true
        mode = Mode.LISTENING
        val id = turn
        android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed({ if (id == turn) listen() }, 250)
    }

    private fun applyVoice() {
        tts.setSpeechRate(1.15f)
        val name = prefs.getString("voice", "")
        runCatching { tts.voices?.firstOrNull { it.name == name }?.let { tts.voice = it } }
    }

    fun voices(): List<String> = runCatching {
        val language = java.util.Locale.getDefault().language
        tts.voices.orEmpty().filter { it.locale.language == language }.map { it.name }.sorted()
    }.getOrDefault(emptyList())

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = activity.runOnUiThread { spoken(id) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = activity.runOnUiThread { spoken(id) }
        })
        if (serverUrl.isNotBlank()) checkConnection()
    }

    fun save(url: String, token: String) {
        prefs.edit().putString("url", url.trim()).putString("token", token.trim()).apply()
        checkConnection()
    }

    fun checkConnection() {
        if (!serverUrl.startsWith("https://")) {
            online = "Online AI: enter an https:// server address"
            return
        }
        online = "Online AI: checking..."
        thread {
            val result = runCatching { request(null) }
            activity.runOnUiThread {
                online = result.fold(
                    { "Online AI: connected" },
                    { "Online AI: disconnected (${it.message})" })
            }
        }
    }

    private fun request(body: JSONObject?): JSONObject {
        val c = URL(serverUrl).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 45000
            c.setRequestProperty("Authorization", "Bearer $appToken")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code < 400) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (code >= 400 || json == null) throw Exception(json?.optString("error").orEmpty().ifEmpty { "HTTP $code" })
            return json
        } finally {
            c.disconnect()
        }
    }

    fun startConversation() {
        stop()
        conversation = true
        listen()
    }

    /** Ends listening when the app is hidden, but lets "Opening ..." finish. */
    fun background() {
        conversation = false
        if (mode != Mode.SPEAKING) stop()
    }

    fun stop() {
        conversation = false
        turn++
        recognizer?.destroy()
        recognizer = null
        tts.stop()
        mode = Mode.IDLE
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            fail("No speech service found. Install or enable the Google app, or type instead.")
            return
        }
        error = ""
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(activity)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (heard.isNullOrBlank()) stop() else handle(heard)
            }
            override fun onError(code: Int) = fail(when (code) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything. Tap to try again."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech needs internet, or an offline language pack."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is missing."
                else -> "Speech recognition error $code"
            })
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partial: Bundle?) {}
            override fun onEvent(type: Int, params: Bundle?) {}
        })
        mode = Mode.LISTENING
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    fun fail(message: String) {
        stop()
        error = message
    }

    fun send(text: String) {
        stop()
        handle(text)
    }

    private fun handle(text: String) {
        error = ""
        chat.add(Line(true, text))
        val said = text.lowercase().trim().trimEnd('.', '?', '!')
            .replace(Regex("^(?:hey |ok |okay )?(?:shelton|shelele)[, ]+"), "")
        if (said == "stop" || said == "goodbye") return stop()
        val locked = activity.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        val sensitive = Regex("\\b(read|check|call|phone|ring|dial|open|launch|start|send|message|messages|text|reply|remind|auto|notifications?)\\b")
        if (locked && sensitive.containsMatchIn(said)) return reply("Unlock your phone first.")
        val local = runCatching { offline(said) }.getOrElse { "I couldn't do that: ${it.message}" }
        if (local != null) return reply(local)
        if (!serverUrl.startsWith("https://")) return reply("I can't reach online AI yet. Add your server in Settings.")

        mode = Mode.THINKING
        val id = ++turn
        history.add("user" to text)
        val messages = JSONArray()
        history.takeLast(12).forEach {
            messages.put(JSONObject().put("role", it.first).put("content", it.second))
        }
        thread {
            val result = runCatching { request(JSONObject().put("messages", messages)).getString("reply") }
            activity.runOnUiThread {
                if (id != turn) return@runOnUiThread
                result.fold({
                    online = "Online AI: connected"
                    history.add("assistant" to it)
                    reply(it)
                }, {
                    history.removeLastOrNull()
                    online = "Online AI: disconnected"
                    fail("AI request failed: ${it.message}")
                })
            }
        }
    }

    private fun reply(text: String) {
        chat.add(Line(false, text))
        mode = Mode.SPEAKING
        val id = (++turn).toString()
        applyVoice()
        val ok = ttsReady && tts.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
        if (!ok) stop()
    }

    private fun spoken(id: String?) {
        if (id != turn.toString() || mode != Mode.SPEAKING) return
        if (conversation) listen() else mode = Mode.IDLE
    }

    /** Returns an answer for phone commands, or null to ask the online AI. */
    private fun offline(said: String): String? {
        if (Regex("(?:(?:can|could) you )?(?:please )?(?:open|go to|visit|show) (?:my |the )?(?:web ?site|rizz doctor(?: web ?site)?)").matches(said))
            return open(Intent(Intent.ACTION_VIEW, Uri.parse("https://rizz-doctor.rizzdoctorzw.workers.dev/")), "your website")
        Regex("(?:set (?:an? )?alarm (?:for|at)|wake me (?:up )?at) (\\d{1,2})(?:[: ](\\d{2}))? ?([ap])?\\.?(?:m\\.?)?").matchEntire(said)?.let {
            var hour = it.groupValues[1].toInt()
            val minute = it.groupValues[2].toIntOrNull() ?: 0
            val half = it.groupValues[3]
            if (half.isNotEmpty()) hour = hour % 12 + if (half == "p") 12 else 0
            if (hour > 23 || minute > 59) return "That time doesn't look right."
            return open(Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                .putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true), "your alarm")
        }
        if (Regex("(?:(?:hi|hello|hey)(?: there| shelton| shelele)?|shelton)").matches(said))
            return "Hi, how can I help?"
        if (Regex("(?:(?:can|could) you )?(?:please )?(?:(?:close|exit|minimi[sz]e)(?: \\S+){0,3}|go (?:to (?:the )?)?home(?: screen)?)").matches(said)) {
            conversation = false
            activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Done."
        }
        messageCommand(said)?.let { return it }
        if (said in listOf("what time is it", "what is the time", "what's the time", "time"))
            return "It's " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        if (said in listOf("what is today's date", "what's today's date", "what is the date", "what's the date", "what day is it", "date"))
            return "Today is " + DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        if (said.contains("battery") && said.split(" ").size <= 5) {
            val b = activity.getSystemService(BatteryManager::class.java)
            return "Battery is at ${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} percent."
        }
        if (said in listOf("torch on", "torch off", "turn on the torch", "turn off the torch",
                "flashlight on", "flashlight off", "turn on the flashlight", "turn off the flashlight")) {
            val cam = activity.getSystemService(CameraManager::class.java)
            val id = cam.cameraIdList.firstOrNull {
                cam.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "I can't find a torch on this phone."
            val on = !said.contains("off")
            cam.setTorchMode(id, on)
            return if (on) "Torch on." else "Torch off."
        }
        val ask = Regex("^(?:(?:hey |ok |okay )?shelele[, ]+)?(?:(?:can|could|will|would) (?:you |u )?)?(?:please )?(?:open|launch|start) (?:up )?(.+)$")
        ask.matchEntire(said)?.let { match ->
            fun plain(t: String) = t.lowercase().filter { it.isLetterOrDigit() }
            val name = match.groupValues[1]
                .replace(Regex("\\b(?:for me|please|the|my|app|application)\\b"), "").trim()
            val wanted = plain(name)
            if (wanted == "settings") return open(Intent(Settings.ACTION_SETTINGS), "settings")
            val pm = activity.packageManager
            val apps = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            val app = apps.firstOrNull { plain(it.loadLabel(pm).toString()) == wanted }
                ?: apps.firstOrNull { wanted.length > 2 && plain(it.loadLabel(pm).toString()).contains(wanted) }
            if (app != null) {
                val intent = pm.getLaunchIntentForPackage(app.activityInfo.packageName)
                    ?: return "I can't open $name."
                return open(intent, app.loadLabel(pm).toString())
            }
            // Only answer for short app-like requests; let the AI handle things like "start a story".
            if (said.startsWith("open ")) return "I couldn't find an app called $name."
        }
        Regex("(?:call|dial) ([+0-9 ]{3,})").matchEntire(said)?.let {
            val number = it.groupValues[1].replace(" ", "")
            return open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")), "the dialler")
        }
        if (said == "help") return "Try: what time is it, battery, torch on, open WhatsApp, or dial a number."
        return null
    }

    var autoReply
        get() = prefs.getBoolean("auto", false)
        set(value) { prefs.edit().putBoolean("auto", value).apply() }
    var allowed
        get() = prefs.getString("allowed", "").orEmpty()
        set(value) { prefs.edit().putString("allowed", value).apply() }
    var apps
        get() = prefs.getString("apps", "whatsapp,sms").orEmpty()
        set(value) { prefs.edit().putString("apps", value).apply() }
    var style
        get() = prefs.getString("style", "").orEmpty()
        set(value) { prefs.edit().putString("style", value).apply() }
    var mark
        get() = prefs.getBoolean("mark", false)
        set(value) { prefs.edit().putBoolean("mark", value).apply() }
    var note
        get() = prefs.getString("note", "").orEmpty()
        set(value) { prefs.edit().putString("note", value).apply() }

    private fun call(said: String): String? {
        val match = Regex("(?:(?:can|could|will) (?:you |u )?)?(?:please )?(?:call|phone|ring) (\\D+)")
            .matchEntire(said) ?: return null
        val wanted = match.groupValues[1].removeSuffix(" please").removePrefix("my ").trim()
        val needed = arrayOf(android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.CALL_PHONE)
        if (needed.any { activity.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }) {
            conversation = false
            activity.requestPermissions(needed, 1)
            return "Please allow contacts and phone calls, then ask me again."
        }
        val phone = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val columns = arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
        val found = LinkedHashMap<String, String>()
        activity.contentResolver.query(phone, columns, null, null, null)?.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val number = it.getString(1) ?: continue
                if (name.contains(wanted, true)) found.putIfAbsent(name, number)
            }
        }
        val exact = found.keys.filter { it.trim().equals(wanted, true) }
        val names = exact.ifEmpty { found.keys.toList() }
        if (names.isEmpty()) return "I couldn't find $wanted in your contacts."
        if (names.size > 1) return "I found ${names.take(4).joinToString(", ")}. Say call and the full name."
        conversation = false
        activity.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", found.getValue(names[0]), null)))
        return "Calling ${names[0]}."
    }

    private fun reminder(said: String): String? {
        if (!said.startsWith("remind me")) return null
        Regex("remind me (?:to |about )?(.+?) in (\\d+) (second|minute|hour)s?").matchEntire(said)?.let {
            val (what, amount, unit) = it.destructured
            val seconds = amount.toLong() * when (unit) { "hour" -> 3600; "minute" -> 60; else -> 1 }
            if (seconds !in 1..86400) return "I can set reminders up to 24 hours."
            conversation = false
            activity.startActivity(Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, seconds.toInt())
                .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, what)
                .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true))
            return "I asked your clock app to remind you in $amount ${unit}s."
        }
        return "Say, for example: remind me to call mum in 10 minutes."
    }

    private fun textContact(said: String): String? {
        val m = Regex("(?:send (?:a )?(?:message|text|sms) to|text) (.+?)(?: (?:saying|that) (.+))?").matchEntire(said) ?: return null
        val wanted = m.groupValues[1].removePrefix("my ")
        if (activity.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            conversation = false
            activity.requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 2)
            return "Please allow contacts, then ask me again."
        }
        val phone = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val found = LinkedHashMap<String, String>()
        activity.contentResolver.query(phone, arrayOf(
            android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val number = it.getString(1) ?: continue
                if (name.contains(wanted, true)) found.putIfAbsent(name, number)
            }
        }
        val names = found.keys.filter { it.equals(wanted, true) }.ifEmpty { found.keys.toList() }
        if (names.isEmpty()) return "I couldn't find $wanted in your contacts."
        if (names.size > 1) return "I found ${names.take(4).joinToString(", ")}. Say the full name."
        conversation = false
        activity.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", found.getValue(names[0]), null))
            .putExtra("sms_body", m.groupValues[2]))
        return "Your message to ${names[0]} is ready. Tap send."
    }

    private fun messageCommand(said: String): String? {
        reminder(said)?.let { return it }
        textContact(said)?.let { return it }
        if (Regex("(?:read|check)(?: me)?(?: my)? notifications").matches(said)) {
            val service = MessageService.instance ?: return "Turn on notification access for me first."
            return service.current().joinToString(". ").ifEmpty { "You have no notifications." }
        }
        call(said)?.let { return it }
        if (Regex("(?:read|check)(?: me)?(?: my)?(?: new)? messages|(?:any )?new messages").matches(said)) {
            if (Inbox.messages.isEmpty()) return "I have no new messages. Check that notification access is on."
            return Inbox.messages.takeLast(5).joinToString(". ") { "${it.sender} says: ${it.text}" }
        }
        if (Regex("(?:turn |switch )?(?:on auto[ -]?reply|auto[ -]?reply on)").matches(said)) {
            autoReply = true
            return "Auto reply is on for the contacts you allowed."
        }
        if (Regex("(?:turn |switch )?(?:off auto[ -]?reply|auto[ -]?reply off)|stop auto[ -]?reply(?:ing)?").matches(said)) {
            autoReply = false
            return "Auto reply is off."
        }
        Regex("reply to (.+?) (?:saying|that) (.+)").matchEntire(said)?.let {
            val (name, text) = it.destructured
            val m = Inbox.find(name) ?: return "I have no recent message from $name."
            return if (Inbox.reply(activity, m, text)) "Sent to ${m.sender}." else "I couldn't reply in that app."
        }
        Regex("open (?:the )?(?:chat|conversation|message)s? (?:with|from) (.+)").matchEntire(said)?.let {
            val m = Inbox.find(it.groupValues[1]) ?: return "I have no recent message from them."
            conversation = false
            return if (Inbox.open(m)) "Opening ${m.sender}." else "I couldn't open that chat."
        }
        if (said == "open messages" || said == "open my messages")
            return open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING), "messages")
        if (said in listOf("open calls", "open phone", "open dialer", "open dialler"))
            return open(Intent(Intent.ACTION_DIAL), "the dialler")
        return null
    }

    private fun open(intent: Intent, name: String): String {
        conversation = false
        activity.startActivity(intent)
        return "Opening $name."
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
