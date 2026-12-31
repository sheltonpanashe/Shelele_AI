#!/data/data/com.termux/files/usr/bin/bash
set -e

cd ~/SheltonOfficial/Shelele_AI

STAMP=$(date +%Y%m%d_%H%M%S)
BACKUP="backups/Shelele_V3_before_gesture_$STAMP"

echo "=== SHELELE V3 GESTURE UPDATE ==="

mkdir -p "$BACKUP"

# Never overwrite an existing implementation.
if [ -e app/src/main/java/com/shelele/ai/VoiceInteraction.kt ]; then
    echo "VoiceInteraction.kt already exists. Stopping safely."
    exit 1
fi

echo "Creating backup..."
cp app/src/main/AndroidManifest.xml "$BACKUP/"
cp app/src/main/java/com/shelele/ai/Control.kt "$BACKUP/"

python3 - <<'PY'
from pathlib import Path

manifest = Path("app/src/main/AndroidManifest.xml")
control = Path("app/src/main/java/com/shelele/ai/Control.kt")

m = manifest.read_text()

if ".SheleleVoiceInteractionService" in m:
    raise SystemExit("Voice interaction service already registered.")

service_entries = """
        <service
            android:name=".SheleleVoiceInteractionService"
            android:label="Shelele AI"
            android:permission="android.permission.BIND_VOICE_INTERACTION"
            android:exported="true">
            <intent-filter>
                <action android:name="android.service.voice.VoiceInteractionService"/>
            </intent-filter>
            <meta-data
                android:name="android.voice_interaction"
                android:resource="@xml/voice_interaction"/>
        </service>

        <service
            android:name=".SheleleSessionService"
            android:permission="android.permission.BIND_VOICE_INTERACTION"
            android:exported="true"/>

        <service
            android:name=".SheleleRecognitionService"
            android:permission="android.permission.BIND_SPEECH_RECOGNITION_SERVICE"
            android:exported="true">
            <intent-filter>
                <action android:name="android.speech.RecognitionService"/>
                <category android:name="android.intent.category.DEFAULT"/>
            </intent-filter>
            <meta-data
                android:name="android.speech"
                android:resource="@xml/recognition_service"/>
        </service>
"""

if '        <activity' not in m:
    raise SystemExit("Manifest activity insertion point not found.")

m = m.replace('        <activity', service_entries + '\n        <activity', 1)
manifest.write_text(m)

p = control.read_text()
anchor = '                TextButton(onClick = { go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {'

if anchor not in p:
    raise SystemExit("Control dialog insertion point not found.")

button = '''                TextButton(onClick = { go(Settings.ACTION_VOICE_INPUT_SETTINGS) }) {
                    Text("Set Shelele as default digital assistant")
                }
'''

p = p.replace(anchor, button + anchor, 1)
control.write_text(p)

print("Manifest and assistant settings updated.")
PY

mkdir -p app/src/main/res/xml

cat > app/src/main/res/xml/voice_interaction.xml <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<voice-interaction-service
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:sessionService="com.shelele.ai.SheleeSessionService"
    android:recognitionService="com.shelele.ai.SheleeRecognitionService"
    android:supportsAssist="true"
    android:supportsLaunchVoiceAssistFromKeyguard="true"
    android:supportsLocalInteraction="true"/>
XML

# Correct the component names to match the Kotlin classes.
sed -i 's/SheleeSessionService/SheleleSessionService/g; s/SheleeRecognitionService/SheleleRecognitionService/g' \
    app/src/main/res/xml/voice_interaction.xml

cat > app/src/main/res/xml/recognition_service.xml <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<recognition-service
    xmlns:android="http://schemas.android.com/apk/res/android"/>
XML

cat > app/src/main/java/com/shelele/ai/VoiceInteraction.kt <<'KOTLIN'
package com.shelele.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

/**
 * Android system entry point when Shelele is selected
 * as the device's default digital assistant.
 */
class SheleleVoiceInteractionService : VoiceInteractionService()

class SheleleSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return SheleleVoiceSession(this)
    }
}

class SheleleVoiceSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)

        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("wake", true)
        }

        runCatching { startVoiceActivity(intent) }
        hide()
    }
}

/**
 * Vosk-backed Android RecognitionService.
 * Uses the same offline model downloaded by the GitHub build workflow.
 */
class SheleleRecognitionService : RecognitionService(), RecognitionListener {

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var speech: SpeechService? = null
    private var activeCallback: Callback? = null
    private var loading = false

    override fun onCreate() {
        super.onCreate()
        loadModel()
    }

    private fun loadModel() {
        if (model != null || loading) return
        loading = true

        StorageService.unpack(
            this,
            "model-en-us",
            "model",
            { loaded ->
                model = loaded
                loading = false
            },
            {
                loading = false
            }
        )
    }

    override fun onStartListening(
        recognizerIntent: Intent?,
        listener: Callback?
    ) {
        cancelRecognition()
        activeCallback = listener

        val currentModel = model
        if (currentModel == null) {
            listener?.error(SpeechRecognizer.ERROR_SERVER)
            loadModel()
            return
        }

        try {
            val r = Recognizer(currentModel, 16000.0f)
            recognizer = r

            val service = SpeechService(r, 16000.0f)
            speech = service

            listener?.readyForSpeech(Bundle())
            service.startListening(this)
        } catch (_: Exception) {
            listener?.error(SpeechRecognizer.ERROR_AUDIO)
            cancelRecognition()
        }
    }

    override fun onStopListening(listener: Callback?) {
        runCatching { speech?.stop() }
    }

    override fun onCancel(listener: Callback?) {
        cancelRecognition()
    }

    override fun onPartialResult(hypothesis: String?) {
        val text = parseText(hypothesis) ?: return
        val result = Bundle().apply {
            putStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION,
                arrayListOf(text)
            )
        }
        activeCallback?.partialResults(result)
    }

    override fun onResult(hypothesis: String?) {
        val text = parseText(hypothesis) ?: return
        sendResult(text)
    }

    override fun onFinalResult(hypothesis: String?) {
        val text = parseText(hypothesis)
        if (text != null) sendResult(text)
        else activeCallback?.error(SpeechRecognizer.ERROR_NO_MATCH)
        cancelRecognition()
    }

    private fun sendResult(text: String) {
        val result = Bundle().apply {
            putStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION,
                arrayListOf(text)
            )
        }
        activeCallback?.results(result)
    }

    private fun parseText(json: String?): String? {
        return runCatching {
            JSONObject(json ?: "{}").optString("text").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    override fun onError(exception: Exception?) {
        activeCallback?.error(SpeechRecognizer.ERROR_AUDIO)
        cancelRecognition()
    }

    override fun onTimeout() {
        activeCallback?.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        cancelRecognition()
    }

    private fun cancelRecognition() {
        runCatching { speech?.stop() }
        runCatching { speech?.shutdown() }
        speech = null

        runCatching { recognizer?.close() }
        recognizer = null
    }

    override fun onDestroy() {
        cancelRecognition()
        runCatching { model?.close() }
        model = null
        super.onDestroy()
    }
}
KOTLIN

echo
echo "=== VALIDATING XML AND PATCH ==="

python3 - <<'PY'
import xml.etree.ElementTree as ET
from pathlib import Path

files = [
    "app/src/main/AndroidManifest.xml",
    "app/src/main/res/xml/voice_interaction.xml",
    "app/src/main/res/xml/recognition_service.xml",
]

for name in files:
    ET.parse(name)
    print("XML OK:", name)

source = Path("app/src/main/java/com/shelele/ai/VoiceInteraction.kt").read_text()
for required in [
    "SheleleVoiceInteractionService",
    "SheleleSessionService",
    "SheleleRecognitionService",
    "startVoiceActivity",
]:
    if required not in source:
        raise SystemExit("Missing implementation: " + required)

print("Kotlin implementation checks passed.")
PY

git diff --check

echo
echo "=== BACKUP ==="
echo "$BACKUP"

echo
echo "=== CHANGED FILES ==="
git status --short

echo
echo "Shelele V3 gesture integration files created."
echo "Build with GitHub Actions before selecting Shelele as assistant."
