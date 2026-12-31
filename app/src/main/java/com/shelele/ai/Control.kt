package com.shelele.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }
}

@Composable
fun ControlDialog(a: Assistant, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("shelele", Context.MODE_PRIVATE)
    var wake by remember { mutableStateOf(prefs.getBoolean("wake", false)) }
    var strict by remember { mutableStateOf(prefs.getBoolean("strict", false)) }
    var auto by remember { mutableStateOf(a.autoReply) }
    var charge by remember { mutableStateOf(prefs.getBoolean("charge", true)) }
    var text by remember { mutableStateOf(prefs.getString("chargeText", "").orEmpty().ifBlank { DEFAULT_CHARGE }) }
    var voice by remember { mutableStateOf(prefs.getString("voice", "").orEmpty()) }
    var menu by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        WakeService.sync(context)
    }
    fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun go(action: String, own: Boolean = false) {
        val intent = Intent(action)
        if (own) intent.data = Uri.parse("package:${context.packageName}")
        runCatching { context.startActivity(intent) }
    }

    AlertDialog(onDismissRequest = close,
        title = { Text("Assistant control") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Toggle("Wake word \"Shelton\"", wake) {
                    wake = it
                    prefs.edit().putBoolean("wake", it).apply()
                    if (it && !granted(Manifest.permission.RECORD_AUDIO))
                        ask.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    else WakeService.sync(context)
                }
                Toggle("Only \"Hey Shelton\" (less sensitive)", strict) {
                    strict = it
                    prefs.edit().putBoolean("strict", it).apply()
                }
                var screenOff by remember { mutableStateOf(prefs.getBoolean("screenOff", true)) }
                Toggle("Listen with screen off (uses more battery)", screenOff) {
                    screenOff = it
                    prefs.edit().putBoolean("screenOff", it).apply()
                    WakeService.sync(context)
                    WakeService.pause(false)
                }
                Toggle("Auto reply", auto) { auto = it; a.autoReply = it }
                Toggle("Charger announcement", charge) {
                    charge = it
                    prefs.edit().putBoolean("charge", it).apply()
                }
                OutlinedTextField(text, {
                    text = it
                    prefs.edit().putString("chargeText", it).apply()
                }, label = { Text("Announcement") })
                TextButton(onClick = { menu = true }) { Text("Voice: " + voice.ifEmpty { "default" }) }
                DropdownMenu(menu, { menu = false }) {
                    (listOf("") + a.voices()).forEach { name ->
                        DropdownMenuItem(text = { Text(name.ifEmpty { "default" }) }, onClick = {
                            voice = name
                            prefs.edit().putString("voice", name).apply()
                            menu = false
                        })
                    }
                }

                // Reading tick redraws the status lines every second.
                if (tick >= 0) Text("Status (tap to fix)")
                Text("Wake service: ${WakeService.status}")
                fun label(name: String, ok: Boolean) = (if (ok) "✓ " else "✗ ") + name
                val notify = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
                TextButton(onClick = {
                    val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
                    ask.launch(list.toTypedArray())
                }) { Text(label("Microphone and notifications", granted(Manifest.permission.RECORD_AUDIO) && notify)) }
                TextButton(onClick = { go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) {
                    Text("Blocked? Tap here, then ⋮ → Allow restricted settings")
                }
                TextButton(onClick = { go(Settings.ACTION_VOICE_INPUT_SETTINGS) }) {
                    Text("Set Shelele as default digital assistant")
                }
                TextButton(onClick = { go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {
                    Text(label("Notification access (replies, charger)", MessageService.instance != null))
                }
                TextButton(onClick = { go(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }) {
                    Text(label("Display over other apps (wake-up)", Settings.canDrawOverlays(context)))
                }
                TextButton(onClick = { go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) {
                    Text(label("No battery restrictions", context.getSystemService(PowerManager::class.java)
                        .isIgnoringBatteryOptimizations(context.packageName)))
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Done") } })
}
