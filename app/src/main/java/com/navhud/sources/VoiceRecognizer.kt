package com.navhud.sources

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.navhud.Monitor
import com.navhud.Prefs
import com.navhud.R
import com.navhud.engine.*

/**
 * Continuous OFFLINE voice recognition using Android's ON-DEVICE recognizer (API 33+).
 * It never falls back to the cloud recognizer: if no on-device model exists for the chosen
 * language the source simply reports "unavailable". Audio is never recorded or stored by this app.
 * Must be used from the main thread.
 */
class VoiceRecognizer(private val ctx: Context) {
    private val h = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var running = false
    private var lastText = ""
    private var lastTextAt = 0L

    fun start(): Boolean {
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) {
            Monitor.voiceNote = ctx.getString(R.string.voice_status_unsupported); return false
        }
        rec = SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx).also { it.setRecognitionListener(listener) }
        running = true; Monitor.voiceRunning = true; Monitor.voiceNote = ""
        listen()
        return true
    }

    fun stop() {
        running = false; Monitor.voiceRunning = false
        h.removeCallbacksAndMessages(null)
        rec?.cancel(); rec?.destroy(); rec = null
    }

    private fun busyAudio(): Boolean {
        val m = (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).mode
        return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION || m == AudioManager.MODE_RINGTONE
    }

    private fun listen() {
        if (!running) return
        if (busyAudio()) { h.postDelayed({ listen() }, 2000); return } // do not interfere with phone calls
        val tag = Prefs.voiceLang.let { if (it == "auto") java.util.Locale.getDefault().toLanguageTag() else it }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        try { rec?.startListening(i) } catch (e: Exception) { h.postDelayed({ listen() }, 1000) }
    }

    private fun handle(b: Bundle?, partial: Boolean) {
        val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
        val scores = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
        for ((idx, text) in list.withIndex()) {
            val p = PhraseDictionary.parse(text) ?: continue
            val now = System.currentTimeMillis()
            if (text == lastText && now - lastTextAt < 1500) return // duplicate partial/final of the same phrase
            lastText = text; lastTextAt = now
            val sc = scores?.getOrNull(idx)?.takeIf { it >= 0f } ?: 0.8f
            val conf = p.confidence * sc * (if (partial) 0.85f else 1f)
            NavigationCommandManager.submit(
                NavResult(p.command, p.status, p.distanceM, SourceType.VOICE, null, now, conf,
                    roundDir = p.roundDir, exitNumber = p.exitNumber,
                    roadName = p.roadName, heading = p.heading)
            )
            return // only the best navigation-related hypothesis; the transcript is never stored
        }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(b: Bundle?) = handle(b, true)
        override fun onResults(b: Bundle?) { handle(b, false); h.postDelayed({ listen() }, 100) }
        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                    Monitor.voiceNote = "No offline model for this language"
                    Monitor.voiceRunning = false; running = false; return
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { Monitor.voiceRunning = false; running = false; return }
            }
            h.postDelayed({ listen() }, if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1000 else 250)
        }
        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rms: Float) {}
        override fun onBufferReceived(buf: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, b: Bundle?) {}
    }
}
