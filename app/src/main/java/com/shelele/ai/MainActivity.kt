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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF050914)
private val SurfaceDark = Color(0xFF101A2B)
private val Cyan = Color(0xFF73E8FF)
private val Purple = Color(0xFF925CFF)
private val Muted = Color(0xFF9BAAC3)

class MainActivity : ComponentActivity() {
    private lateinit var assistant: Assistant

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        assistant = Assistant(this)
        handleWake(intent)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Background,
                    surface = SurfaceDark,
                    primary = Cyan
                )
            ) {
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
        if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            assistant.chat.clear()
        }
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
        runCatching {
            android.service.notification.NotificationListenerService.requestRebind(
                android.content.ComponentName(this, MessageService::class.java)
            )
        }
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

    val askMic = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (it) a.startConversation()
        else a.fail(
            "Microphone denied. Allow it in phone Settings > Apps > Shelele AI > Permissions."
        )
    }

    val toggle: () -> Unit = {
        if (a.mode != Mode.IDLE) {
            a.stop()
        } else if (
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            a.startConversation()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val locked = context.getSystemService(
        android.app.KeyguardManager::class.java
    ).isKeyguardLocked

    val prefs = context.getSharedPreferences("shelele", 0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF17244A),
                        Color(0xFF0B1022),
                        Background
                    )
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {

        // TOP BAR
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "SHELELE",
                    color = Cyan,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp
                )
                Text(
                    "YOUR INTELLIGENT ASSISTANT",
                    color = Muted,
                    fontSize = 9.sp,
                    letterSpacing = 1.5.sp
                )
            }

            TextButton(
                onClick = {
                    if (!locked) messages = true
                    else a.fail("Unlock your phone first.")
                }
            ) {
                Text("Messages", color = Color.White, fontSize = 12.sp)
            }

            TextButton(
                onClick = {
                    if (!locked) settings = true
                    else a.fail("Unlock your phone first.")
                }
            ) {
                Text("Settings", color = Cyan, fontSize = 12.sp)
            }
        }

        // SCROLLABLE DASHBOARD
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {

            Spacer(Modifier.height(20.dp))

            Text(
                "Hello there 👋",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "What can I help you with today?",
                color = Muted,
                fontSize = 14.sp
            )

            Spacer(Modifier.height(12.dp))

            // VOICE ORB
            Orb(
                a.mode,
                Modifier.align(Alignment.CenterHorizontally),
                toggle
            )

            Text(
                when (a.mode) {
                    Mode.IDLE -> "I'm ready when you are"
                    Mode.LISTENING -> "I'm listening..."
                    Mode.THINKING -> "Thinking..."
                    Mode.SPEAKING -> "Speaking..."
                },
                color = Cyan,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            Spacer(Modifier.height(16.dp))

            // STATUS CARD
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = SurfaceDark
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(9.dp)
                                .background(
                                    if (a.mode == Mode.IDLE) Cyan else Purple,
                                    CircleShape
                                )
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            when (a.mode) {
                                Mode.IDLE -> "SYSTEM READY"
                                Mode.LISTENING -> "VOICE ACTIVE"
                                Mode.THINKING -> "PROCESSING"
                                Mode.SPEAKING -> "RESPONDING"
                            },
                            color = Cyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(7.dp))
                    Text(a.online, color = Color.LightGray, fontSize = 12.sp)

                    if (a.error.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            a.error,
                            color = Color(0xFFFF8A80),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (prefs.getBoolean("auto", false) && MessageService.instance == null) {
                Text(
                    "⚠ Auto reply needs notification access.",
                    color = Color(0xFFFFD180),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else if (
                prefs.getBoolean("auto", false) && a.allowed.isBlank()
            ) {
                Text(
                    "⚠ Add permitted contacts in Messages settings.",
                    color = Color(0xFFFFD180),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(Modifier.height(22.dp))

            // QUICK ACTIONS
            SectionTitle("QUICK ACTIONS", "Everyday commands")

            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                QuickAction("🌐", "Website", Modifier.weight(1f)) {
                    if (locked) a.fail("Unlock your phone first.")
                    else a.send("open my website")
                }

                QuickAction("💬", "Messages", Modifier.weight(1f)) {
                    if (locked) a.fail("Unlock your phone first.")
                    else a.send("read messages")
                }
            }

            Spacer(Modifier.height(9.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                QuickAction("🔦", "Torch", Modifier.weight(1f)) {
                    a.send("torch on")
                }

                QuickAction("🔋", "Battery", Modifier.weight(1f)) {
                    a.send("battery")
                }
            }

            Spacer(Modifier.height(24.dp))

            // AI TOOLS
            SectionTitle("AI TOOLBOX", "Explore Shelele's capabilities")

            Spacer(Modifier.height(10.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ToolCard("🎨", "Image Studio", "AI images", Modifier.weight(1f)) {
                    a.fail("AI Image Studio is coming in a future V2 update.")
                }

                ToolCard("🎬", "Video Studio", "AI videos", Modifier.weight(1f)) {
                    a.fail("AI Video Generator is coming in a future V2 update.")
                }
            }

            Spacer(Modifier.height(9.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ToolCard("🌍", "Researcher", "Explore the web", Modifier.weight(1f)) {
                    a.fail("Web Researcher is coming in a future V2 update.")
                }

                ToolCard("🌐", "Translator", "Multiple languages", Modifier.weight(1f)) {
                    a.fail("AI Translator is coming in a future V2 update.")
                }
            }

            Spacer(Modifier.height(9.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ToolCard("📚", "Study Tutor", "Learn with AI", Modifier.weight(1f)) {
                    a.fail("Study Tutor is coming in a future V2 update.")
                }

                ToolCard("📄", "Documents", "Read documents", Modifier.weight(1f)) {
                    a.fail("Document Reader is coming in a future V2 update.")
                }
            }

            Spacer(Modifier.height(9.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ToolCard("🎵", "Music Studio", "Create music", Modifier.weight(1f)) {
                    a.fail("Music Studio is coming in a future V2 update.")
                }

                ToolCard("✉️", "Message AI", "Smart messages", Modifier.weight(1f)) {
                    messages = true
                }
            }

            Spacer(Modifier.height(24.dp))

            // CHAT HISTORY
            SectionTitle("RECENT CONVERSATION", "Your AI chat")

            Spacer(Modifier.height(10.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = SurfaceDark
                )
            ) {
                Column(Modifier.padding(14.dp)) {
                    if (a.chat.isEmpty()) {
                        Text(
                            "Your conversation will appear here.",
                            color = Muted,
                            fontSize = 13.sp
                        )
                    } else {
                        a.chat.takeLast(8).forEach { line ->
                            Text(
                                (if (line.fromUser) "YOU: " else "SHELELE: ") +
                                    line.text,
                                color = if (line.fromUser) Muted else Color.White,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            TextButton(
                onClick = {
                    if (!locked) control = true
                    else a.fail("Unlock your phone first.")
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "VOICE, CHARGER & PERMISSIONS  ⚙",
                    color = Cyan,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(10.dp))
        }

        // CHAT INPUT
        OutlinedTextField(
            value = message,
            onValueChange = { message = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            placeholder = {
                Text("Ask Shelele anything...", color = Muted)
            },
            trailingIcon = {
                IconButton(
                    onClick = {
                        if (message.isNotBlank()) {
                            a.send(message.trim())
                            message = ""
                        }
                    }
                ) {
                    Icon(Icons.Default.Send, "Send", tint = Cyan)
                }
            }
        )

        Spacer(Modifier.height(9.dp))

        // VOICE BUTTON
        Button(
            onClick = toggle,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Cyan,
                contentColor = Background
            )
        ) {
            Icon(
                if (a.mode == Mode.IDLE) Icons.Default.Mic
                else Icons.Default.Stop,
                contentDescription = null
            )
            Spacer(Modifier.width(9.dp))
            Text(
                if (a.mode == Mode.IDLE) "TALK TO SHELELE"
                else "STOP ASSISTANT",
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )
        }
    }

    // EXISTING CONTROL DIALOG
    if (control) ControlDialog(a) { control = false }

    // EXISTING MESSAGE SETTINGS
    if (messages) {
        var auto by remember { mutableStateOf(a.autoReply) }
        var allowed by remember { mutableStateOf(a.allowed) }
        var note by remember { mutableStateOf(a.note) }
        var style by remember { mutableStateOf(a.style) }
        var mark by remember { mutableStateOf(a.mark) }
        var apps by remember { mutableStateOf(a.apps.split(",").toSet()) }

        AlertDialog(
            onDismissRequest = { messages = false },
            title = { Text("Messages") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TextButton(onClick = {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                            )
                        )
                    }) {
                        Text("1. Allow notification access")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto reply", Modifier.weight(1f))
                        Switch(auto, { auto = it })
                    }

                    Text("Auto reply in:")

                    listOf(
                        "whatsapp" to "WhatsApp",
                        "sms" to "Messages (SMS)",
                        "messenger" to "Messenger",
                        "facebook" to "Facebook",
                        "facebooklite" to "Facebook Lite",
                        "telegram" to "Telegram",
                        "instagram" to "Instagram",
                        "other" to "All other messaging apps"
                    ).forEach { (key, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                key in apps,
                                { on ->
                                    apps = if (on) apps + key else apps - key
                                }
                            )
                            Text(label)
                        }
                    }

                    OutlinedTextField(
                        allowed,
                        { allowed = it },
                        label = { Text("Reply to (names, commas, or all)") }
                    )

                    OutlinedTextField(
                        note,
                        { note = it },
                        label = { Text("My situation (e.g. at work)") }
                    )

                    OutlinedTextField(
                        style,
                        { style = it },
                        label = { Text("Examples of how I text") },
                        minLines = 3
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(mark, { mark = it })
                        Text("Mark replies as (Auto-reply)")
                    }

                    Text(
                        "Recent auto-reply results:\n" +
                            context.getSharedPreferences("shelele", 0)
                                .getString("log", "")
                                .orEmpty()
                                .ifEmpty { "none yet" },
                        fontSize = 12.sp
                    )

                    Text(
                        "Messages you auto-reply to are sent to your AI server.",
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    a.autoReply = auto
                    a.allowed = allowed
                    a.note = note
                    a.style = style
                    a.mark = mark
                    a.apps = apps.joinToString(",")
                    messages = false
                }) {
                    Text("Save")
                }
            }
        )
    }

    // EXISTING SERVER SETTINGS
    if (settings) {
        var url by remember { mutableStateOf(a.serverUrl) }
        var token by remember { mutableStateOf(a.appToken) }

        AlertDialog(
            onDismissRequest = { settings = false },
            title = { Text("AI server") },
            text = {
                Column {
                    OutlinedTextField(
                        url,
                        { url = it },
                        label = { Text("Worker address (https://)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        token,
                        { token = it },
                        label = { Text("App password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    a.save(url, token)
                    settings = false
                }) {
                    Text("Save and test")
                }
            }
        )
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column {
        Text(
            title,
            color = Cyan,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.3.sp
        )
        Text(subtitle, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun QuickAction(
    emoji: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .height(76.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF15233B)
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(emoji, fontSize = 23.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ToolCard(
    emoji: String,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .height(105.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF111D32)
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(11.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(emoji, fontSize = 24.sp)
            Spacer(Modifier.height(5.dp))
            Text(
                title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
    }
}

/** Animated Siri-inspired voice orb. */
@Composable
private fun Orb(
    mode: Mode,
    modifier: Modifier,
    tap: () -> Unit
) {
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

    Canvas(
        modifier
            .size(176.dp)
            .clickable(onClick = tap)
    ) {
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
