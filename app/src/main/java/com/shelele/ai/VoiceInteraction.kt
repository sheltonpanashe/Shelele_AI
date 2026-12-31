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
