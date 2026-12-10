package com.liquidos.launcher.overlay

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.ui.A11y
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi
import java.util.Locale

/**
 * Siri: a flowing multicolour glow around the screen edge while listening, live transcript, then a response card.
 * Understands "open <app>" and falls back to a web search. Uses Android's SpeechRecognizer (needs the microphone permission;
 * on a phone without a recognition service it says so instead of failing silently).
 */
class SiriOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {
    override val dismissDirection = Dismiss.NONE
    override val zLevel = 6

    private val glow = GlowView(context)
    private val card = LiquidGlassView(context).apply { glassStyle = LiquidGlassView.STYLE_CHROME; cornerRadius = dp(20f) }
    private val text = TextView(context)
    private val sub = TextView(context)
    private var recognizer: SpeechRecognizer? = null

    init {
        addView(glow, LayoutParams(-1, -1))
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(14f)) }
        text.apply { textSize = 15f; typeface = Fonts.medium; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER }
        sub.apply { textSize = 11f; typeface = Fonts.regular; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER }
        box.addView(text); box.addView(sub)
        card.addView(box, LayoutParams(-1, -2))
        addView(card, LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dpi(14f), 0, dpi(14f), host.profile.homeIndicatorZone + dpi(24f)) })
    }

    /** Opens Siri and starts listening. */
    fun listen() {
        text.text = "Listening…"; sub.text = ""
        open()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            text.text = "Microphone access needed"; sub.text = "Allow the microphone, then ask again."
            host.requestPermission(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            text.text = "Speech recognition isn't available"; sub.text = "Install or enable a speech service (e.g. Google) on this phone."
            return
        }
        val r = SpeechRecognizer.createSpeechRecognizer(context); recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { glow.level = ((v + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(e: Int) { text.text = "I didn't catch that"; sub.text = "Tap anywhere to dismiss"; glow.level = 0f }
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { text.text = it } }
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onResults(b: Bundle?) {
                glow.level = 0f
                val q = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                text.text = q; handle(q)
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }

    private fun handle(q: String) {
        val l = q.lowercase(Locale.getDefault()).trim()
        val open = Regex("^(open|launch|start)\\s+(.+)$").find(l)
        if (open != null) {
            val name = open.groupValues[2]
            val app = AppRepository.visibleApps().firstOrNull { it.label.lowercase(Locale.getDefault()) == name }
                ?: AppRepository.visibleApps().firstOrNull { it.label.lowercase(Locale.getDefault()).contains(name) }
            if (app != null) { sub.text = "Opening ${app.label}"; postDelayed({ close(); host.launch(app, null) }, 450); return }
            sub.text = "I couldn't find “$name”"; return
        }
        sub.text = "Searching the web"
        postDelayed({
            close()
            val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
            if (i.resolveActivity(context.packageManager) != null) host.startIntentSafely(i)
            else host.startIntentSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q))))
        }, 450)
    }

    override fun onWillClose() { recognizer?.destroy(); recognizer = null }
    override fun onClosed() { glow.stop() }
    override fun onWillOpen() { glow.start() }
    override fun onBackgroundTap(x: Float, y: Float) = close()
    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        glow.alpha = c; card.alpha = c; card.translationY = (1f - c) * dp(40f)
    }

    private class GlowView(context: Context) : View(context) {
        var level = 0f
        private var phase = 0f
        private var running = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val m = Matrix()
        private val r = RectF()
        private var shader: LinearGradient? = null
        private val tick = object : Runnable { override fun run() { phase += 0.012f; invalidate(); if (running) postDelayed(this, 16) } }
        fun start() { if (!running) { running = true; if (!A11y.reduceMotion) post(tick) else invalidate() } }
        fun stop() { running = false; removeCallbacks(tick) }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0xFFFF6AC1.toInt(), 0xFFFFA84F.toInt(), 0xFF4FD8FF.toInt(), 0xFF8E6BFF.toInt(), 0xFFFF6AC1.toInt()),
                null, Shader.TileMode.MIRROR)
        }
        override fun onDraw(c: Canvas) {
            val sh = shader ?: return
            m.setTranslate(width * ((phase % 2f) - 0.5f) * 2f, height * (phase % 1f)); sh.setLocalMatrix(m)
            paint.shader = sh
            val d = resources.displayMetrics.density
            val corner = 28 * d
            // soft glow: several widening, fading strokes
            for (i in 6 downTo 1) {
                paint.strokeWidth = (3f + i * (3.5f + level * 5f)) * d
                paint.alpha = (22 + (7 - i) * 9)
                r.set(0f, 0f, width.toFloat(), height.toFloat()); r.inset(paint.strokeWidth / 4f, paint.strokeWidth / 4f)
                c.drawRoundRect(r, corner, corner, paint)
            }
            paint.strokeWidth = 2.5f * d; paint.alpha = 255
            r.set(0f, 0f, width.toFloat(), height.toFloat()); r.inset(d, d)
            c.drawRoundRect(r, corner, corner, paint)
        }
    }
}
