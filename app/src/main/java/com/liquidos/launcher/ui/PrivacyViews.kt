package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper
import android.view.View
import com.liquidos.launcher.core.SystemStateMonitor

/** Orange dot while any app records audio, green dot while another app holds a camera (like the iOS privacy indicators). */
class PrivacyDotView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val h = Handler(Looper.getMainLooper())
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var mic = false
    private val busyCameras = HashSet<String>()

    private val audioCb = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) { mic = configs.isNotEmpty(); update() }
    }
    private val camCb = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(id: String) { busyCameras.remove(id); update() }
        override fun onCameraUnavailable(id: String) { busyCameras.add(id); update() }
    }

    private fun update() { visibility = if (mic || (busyCameras.isNotEmpty() && !SystemStateMonitor.torchOn)) VISIBLE else GONE; invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try { am.registerAudioRecordingCallback(audioCb, h) } catch (_: Exception) {}
        try { cm.registerAvailabilityCallback(camCb, h) } catch (_: Exception) {}
        update()
    }

    override fun onDetachedFromWindow() {
        try { am.unregisterAudioRecordingCallback(audioCb) } catch (_: Exception) {}
        try { cm.unregisterAvailabilityCallback(camCb) } catch (_: Exception) {}
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        p.color = if (busyCameras.isNotEmpty() && !SystemStateMonitor.torchOn) 0xFF30D158.toInt() else 0xFFFF9F0A.toInt()
        c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, p)
    }
}

/** "Silent Mode On / Off" glass pill that drops from the island when the ringer switch changes. */
class SilentHudView(context: Context) : View(context), GlassSampler {
    private val glass = GlassPainter(this)
    private val path = Path()
    private val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var silent = SystemStateMonitor.ringerSilent
    private var shown = false
    private val hide = Runnable { animate().alpha(0f).translationY(-height * 0.3f).setDuration(220).withEndAction { visibility = GONE }.start() }
    private val l = object : SystemStateMonitor.Listener {
        override fun onSystemStateChanged() {
            val now = SystemStateMonitor.ringerSilent
            if (now != silent) { silent = now; flash() }
        }
    }

    init { visibility = GONE; isClickable = false }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); SystemStateMonitor.add(l) }
    override fun onDetachedFromWindow() { SystemStateMonitor.remove(l); removeCallbacks(hide); super.onDetachedFromWindow() }

    private fun flash() {
        removeCallbacks(hide); animate().cancel()
        visibility = VISIBLE; alpha = 0f; translationY = -height * 0.4f; invalidate()
        val ms = if (A11y.reduceMotion) 0L else 260L
        animate().alpha(1f).translationY(0f).setDuration(ms).start()
        postDelayed(hide, 2200)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        path.reset(); path.addRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, Path.Direction.CW)
        glass.draw(c, path, h, dark = true)
        val s = h * 0.55f
        Glyphs.draw(c, Glyphs.G.BELL, h * 0.8f, h / 2, s, if (silent) 0xFFFF3B30.toInt() else 0xFFFFFFFF.toInt())
        if (silent) { p2.color = 0xFFFF3B30.toInt(); p2.strokeWidth = s * 0.09f; p2.strokeCap = Paint.Cap.ROUND; c.drawLine(h * 0.8f - s * 0.4f, h / 2 + s * 0.4f, h * 0.8f + s * 0.4f, h / 2 - s * 0.4f, p2) }
        tp.typeface = Fonts.medium; tp.textSize = h * 0.4f; tp.color = 0xFFFFFFFF.toInt()
        c.drawText(if (silent) "Silent Mode On" else "Silent Mode Off", h * 1.25f, h / 2 + tp.textSize * 0.35f, tp)
    }
    private val p2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun desiredWidth(h: Int): Int { tp.typeface = Fonts.medium; tp.textSize = h * 0.4f; return (h * 1.25f + tp.measureText("Silent Mode Off") + h * 0.6f).toInt() }
}
