package com.liquidos.launcher.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Dictation for the launcher's keyboard: one recognizer at a time, final text handed back to the field. Needs the microphone permission. */
object Dictation {
    private var recognizer: SpeechRecognizer? = null
    var listening = false; private set

    fun available(ctx: Context) = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(ctx: Context, onText: (String) -> Unit, onState: (Boolean) -> Unit) {
        stop()
        if (!available(ctx)) { onState(false); return }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx.applicationContext); recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { listening = true; onState(true) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false; onState(false) }
            override fun onError(e: Int) { listening = false; onState(false); release() }
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onResults(b: Bundle?) {
                listening = false; onState(false)
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onText)
                release()
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    fun stop() { try { recognizer?.stopListening() } catch (_: Exception) { }; listening = false }
    private fun release() { try { recognizer?.destroy() } catch (_: Exception) { }; recognizer = null }
}
