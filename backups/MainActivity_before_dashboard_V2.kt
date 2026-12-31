package com.shelele.ai

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF050914)
private val SurfaceDark = Color(0xFF101A2B)
private val Cyan = Color(0xFF73E8FF)

class MainActivity : ComponentActivity() {
    private lateinit var assistant: Assistant

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        assistant = Assistant(this)
        handleWake(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Background, surface = SurfaceDark, primary = Cyan)) {
                SheleleDashboard(assistant)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleWake(intent)
    }

    private fun handleWake(intent: android.content.Intent) {
        if (!intent.getBooleanExtra("wake", false)) return
        intent.removeExtra("wake")
        if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) assistant.chat.clear()
        overLockScreen(true)
        assistant.wake()
    }

    private fun overLockScreen(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(on)
            setTurnScreenOn(on)
        }
    }

    override fun onStart() {
        super.onStart()
        WakeService.sync(this)
        runCatching { android.service.notification.NotificationListenerService.requestRebind(
            android.content.ComponentName(this, MessageService::class.java)) }
    }

    override fun onStop() {
        super.onStop()
        overLockScreen(false)
        assistant.background()
    }

    override fun onDestroy() {
        assistant.shutdown()
        super.onDestroy()
    }
}

@Composable
fun SheleleDashboard(a: Assistant) {
    var message by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    var messages by remember { mutableStateOf(false) }
    var control by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val list = rememberLazyListState()
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) a.startConversation()
        else a.fail("Microphone denied. Allow it in phone Settings > Apps > Shelele AI > Permissions.")
    }
    val toggle: () -> Unit = {
        if (a.mode != Mode.IDLE) a.stop()
        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) a.startConversation()
        else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(a.chat.size) { if (a.chat.isNotEmpty()) list.animateScrollToItem(a.chat.size - 1) }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF17244A), Color(0xFF080E1B), Background))).safeDrawingPadding().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("SHELELE", color = Cyan, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text("YOUR AI. YOUR VOICE. YOUR ASSISTANT.", color = Color.LightGray, fontSize = 10.sp, letterSpacing = 1.4.sp)
            }
            TextButton(onClick = { if (!context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) messages = true }) { Text("Messages") }
            TextButton(onClick = { if (!context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) settings = true }) { Text("Settings") }
        }
        TextButton(onClick = {
            if (context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
                a.fail("Unlock your phone first.") else control = true
        }) { Text("Voice, charger & permissions") }
        Orb(a.mode, Modifier.align(Alignment.CenterHorizontally), toggle)
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(14.dp)) {
                Text(when (a.mode) {
                    Mode.IDLE -> "● Ready"
                    Mode.LISTENING -> "● Listening..."
                    Mode.THINKING -> "● Thinking..."
                    Mode.SPEAKING -> "● Speaking..."
                }, color = Cyan, fontWeight = FontWeight.Bold)
                Text(a.online, color = Color.LightGray, fontSize = 13.sp)
                Text("Offline commands: say \"help\"", color = Color.LightGray, fontSize = 13.sp)
                if (a.error.isNotEmpty()) Text(a.error, color = Color(0xFFFF8A80), fontSize = 13.sp)
            }
        }
        val prefs = context.getSharedPreferences("shelele", 0)
        val locked = context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        if (prefs.getBoolean("auto", false) && MessageService.instance == null)
            Text("⚠ Auto reply needs notification access (Voice, charger & permissions)", color = Color(0xFFFFD180), fontSize = 13.sp)
        else if (prefs.getBoolean("auto", false) && a.allowed.isBlank())
            Text("⚠ Nobody to reply to yet: open Messages and add names, or all", color = Color(0xFFFFD180), fontSize = 13.sp)
        listOf(listOf("🌐 Website" to "open my website", "💬 Messages" to "read messages"),
            listOf("🔦 Torch on" to "torch on", "🔋 Battery" to "battery")).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, command) ->
                    FilledTonalButton(onClick = {
                        if (locked && command.contains(Regex("open|read"))) a.fail("Unlock your phone first.") else a.send(command)
                    }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text(label) }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
            items(a.chat) {
                Text((if (it.fromUser) "You: " else "Shelele: ") + it.text,
                    color = if (it.fromUser) Color.LightGray else Color.White,
                    modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        OutlinedTextField(value = message, onValueChange = { message = it },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
            placeholder = { Text("Talk to Shelele...") },
            trailingIcon = {
                IconButton(onClick = {
                    if (message.isNotBlank()) { a.send(message.trim()); message = "" }
                }) { Icon(Icons.Default.Send, "Send", tint = Cyan) }
            })
        Spacer(Modifier.height(10.dp))
        Button(onClick = toggle, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Background)) {
            Icon(if (a.mode == Mode.IDLE) Icons.Default.Mic else Icons.Default.Stop, null)
            Spacer(Modifier.width(8.dp))
            Text(if (a.mode == Mode.IDLE) "ACTIVATE SHELELE" else "STOP")
        }
    }

    if (control) ControlDialog(a) { control = false }

    if (messages) {
        var auto by remember { mutableStateOf(a.autoReply) }
        var allowed by remember { mutableStateOf(a.allowed) }
        var note by remember { mutableStateOf(a.note) }
        var style by remember { mutableStateOf(a.style) }
        var mark by remember { mutableStateOf(a.mark) }
        var apps by remember { mutableStateOf(a.apps.split(",").toSet()) }
        AlertDialog(onDismissRequest = { messages = false },
            title = { Text("Messages") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TextButton(onClick = {
                        context.startActivity(android.content.Intent(
                            android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("1. Allow notification access") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto reply", Modifier.weight(1f))
                        Switch(auto, { auto = it })
                    }
                    Text("Auto reply in:")
                    listOf("whatsapp" to "WhatsApp", "sms" to "Messages (SMS)", "messenger" to "Messenger",
                        "facebook" to "Facebook", "facebooklite" to "Facebook Lite",
                        "telegram" to "Telegram", "instagram" to "Instagram",
                        "other" to "All other messaging apps").forEach { (key, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(key in apps, { on -> apps = if (on) apps + key else apps - key })
                            Text(label)
                        }
                    }
                    OutlinedTextField(allowed, { allowed = it },
                        label = { Text("Reply to (names, commas, or all)") })
                    OutlinedTextField(note, { note = it }, label = { Text("My situation (e.g. at work)") })
                    OutlinedTextField(style, { style = it },
                        label = { Text("Examples of how I text") }, minLines = 3)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(mark, { mark = it })
                        Text("Mark replies as (Auto-reply)")
                    }
                    Text("Recent auto-reply results:\n" + context.getSharedPreferences("shelele", 0)
                        .getString("log", "").orEmpty().ifEmpty { "none yet" }, fontSize = 12.sp)
                    Text("Messages you auto-reply to are sent to your AI server.", fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = {
                a.autoReply = auto; a.allowed = allowed; a.note = note; a.style = style; a.mark = mark; a.apps = apps.joinToString(","); messages = false
            }) { Text("Save") } })
    }

    if (settings) {
        var url by remember { mutableStateOf(a.serverUrl) }
        var token by remember { mutableStateOf(a.appToken) }
        AlertDialog(onDismissRequest = { settings = false },
            title = { Text("AI server") },
            text = {
                Column {
                    OutlinedTextField(url, { url = it }, label = { Text("Worker address (https://)") }, singleLine = true)
                    OutlinedTextField(token, { token = it }, label = { Text("App password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = { TextButton(onClick = { a.save(url, token); settings = false }) { Text("Save and test") } })
    }
}

/** Glowing orb that pulses faster while Shelele is busy. Tap to talk or stop. */
@Composable
private fun Orb(mode: Mode, modifier: Modifier, tap: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "shelele_voice_orb")
    val speed = if (mode == Mode.IDLE) 1900 else 520

    val scale by pulse.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(speed, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_scale"
    )

    val glow by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(speed + 250),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_glow"
    )

    Canvas(modifier.size(154.dp).clickable(onClick = tap)) {
        val centerX = size.width / 2
        val centerY = size.height / 2
        val radius = size.minDimension / 2 * scale

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF3D8BFF).copy(alpha = glow),
                    Color(0xFF754BFF).copy(alpha = glow * 0.55f),
                    Color.Transparent
                ),
                center = androidx.compose.ui.geometry.Offset(centerX, centerY),
                radius = radius * 1.45f
            ),
            radius = radius * 1.45f,
            center = androidx.compose.ui.geometry.Offset(centerX, centerY)
        )

        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF83F5FF),
                    Color(0xFF398DFF),
                    Color(0xFF925CFF)
                )
            ),
            radius = radius * 0.57f,
            center = androidx.compose.ui.geometry.Offset(centerX, centerY)
        )

        drawCircle(
            color = Color.White.copy(alpha = 0.65f),
            radius = radius * 0.12f,
            center = androidx.compose.ui.geometry.Offset(
                centerX - radius * 0.18f,
                centerY - radius * 0.20f
            )
        )
    }
}
