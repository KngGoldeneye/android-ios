package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.LiveActivities
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.Stopwatch

/**
 * Lock Screen Live Activity banners: a glass card for the playing song (art, title, transport) and one for a running
 * timer / stopwatch. Sits under the widgets; [desiredHeight] is 0 when nothing is live.
 */
class LockActivityView(context: Context) : View(context), GlassSampler {
    private val glass = GlassPainter(this)
    private val path = Path()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val prev = RectF(); private val play = RectF(); private val next = RectF(); private val stop = RectF()
    var onHeightChanged: () -> Unit = {}
    private var lastCards = -1
    private val listener: () -> Unit = { update() }
    private val tick = object : Runnable { override fun run() { if (windowVisibility != VISIBLE) return; if (cards() > 0) { invalidate(); postDelayed(this, 500) } } }

    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); removeCallbacks(tick); if (visibility == VISIBLE && cards() > 0) post(tick) }
    private fun music() = Prefs.liveActivities && LauncherNotificationService.mediaTitle != null && LauncherNotificationService.isPlaying
    private fun timer() = Prefs.liveActivities && LiveActivities.timerActive
    private fun watch() = Prefs.liveActivities && Stopwatch.running && !timer()
    private fun charging() = Prefs.liveActivities && com.liquidos.launcher.core.SystemStateMonitor.charging
    private fun recording() = Prefs.liveActivities && com.liquidos.launcher.core.ScreenRecordService.recording
    private fun cards() = (if (music()) 1 else 0) + (if (timer() || watch()) 1 else 0) + (if (recording()) 1 else 0) + (if (charging()) 1 else 0)
    private fun cardH() = width * 0.17f
    private fun gap() = width * 0.02f

    fun desiredHeight(w: Int): Int { val n = cards(); return if (n == 0) 0 else (n * w * 0.17f + (n - 1) * w * 0.02f).toInt() }
    private val stateL = object : com.liquidos.launcher.core.SystemStateMonitor.Listener { override fun onSystemStateChanged() = update() }
    private val recL: () -> Unit = { update() }
    private val rec = RectF()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); LauncherNotificationService.add(listener); LiveActivities.add(listener); com.liquidos.launcher.core.SystemStateMonitor.add(stateL); com.liquidos.launcher.core.ScreenRecordService.add(recL); update() }
    override fun onDetachedFromWindow() { LauncherNotificationService.remove(listener); LiveActivities.remove(listener); com.liquidos.launcher.core.SystemStateMonitor.remove(stateL); com.liquidos.launcher.core.ScreenRecordService.remove(recL); removeCallbacks(tick); super.onDetachedFromWindow() }

    private fun update() {
        val n = cards()
        if (n != lastCards) { lastCards = n; onHeightChanged() }
        visibility = if (n == 0) GONE else VISIBLE
        removeCallbacks(tick); if (n > 0) post(tick)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val ch = cardH()
        var y = 0f
        prev.setEmpty(); play.setEmpty(); next.setEmpty(); stop.setEmpty(); rec.setEmpty()
        if (music()) { card(c, y, ch) { drawMusic(c, y, w, ch) }; y += ch + gap() }
        if (timer() || watch()) { card(c, y, ch) { drawTimer(c, y, w, ch) }; y += ch + gap() }
        if (recording()) { card(c, y, ch) { drawRecording(c, y, w, ch) }; y += ch + gap() }
        if (charging()) card(c, y, ch) { drawCharging(c, y, w, ch) }
    }

    private fun drawRecording(c: Canvas, y: Float, w: Float, h: Float) {
        val pad = h * 0.16f; val cy = y + h / 2; val r = h * 0.17f
        p.color = 0xFFFF3B30.toInt(); c.drawCircle(pad + r * 1.6f, cy, r, p)
        tp.typeface = Fonts.medium; tp.color = 0xFFFFFFFF.toInt(); tp.textSize = h * 0.27f; tp.textAlign = Paint.Align.LEFT
        c.drawText("Screen Recording", pad * 2 + r * 3.4f, cy + tp.textSize * 0.35f, tp)
        val sr = h * 0.3f; val sx = w - pad - sr
        p.color = 0xFFFF453A.toInt(); c.drawCircle(sx, cy, sr, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawRoundRect(sx - sr * 0.35f, cy - sr * 0.35f, sx + sr * 0.35f, cy + sr * 0.35f, sr * 0.1f, sr * 0.1f, p)
        rec.set(sx - sr * 1.3f, cy - sr * 1.3f, sx + sr * 1.3f, cy + sr * 1.3f)
    }

    private fun drawCharging(c: Canvas, y: Float, w: Float, h: Float) {
        val pad = h * 0.16f; val cy = y + h / 2
        val lvl = com.liquidos.launcher.core.SystemStateMonitor.batteryLevel
        Glyphs.draw(c, Glyphs.G.BOLT, pad + h * 0.3f, cy, h * 0.5f, 0xFF30D158.toInt())
        tp.typeface = Fonts.medium; tp.color = 0xFFFFFFFF.toInt(); tp.textSize = h * 0.27f; tp.textAlign = Paint.Align.LEFT
        c.drawText("Charging", pad * 2 + h * 0.6f, cy + tp.textSize * 0.35f, tp)
        tp.typeface = Fonts.light; tp.textSize = h * 0.46f; tp.color = 0xFF30D158.toInt(); tp.textAlign = Paint.Align.RIGHT
        c.drawText("$lvl%", w - pad, cy + tp.textSize * 0.35f, tp); tp.textAlign = Paint.Align.LEFT
    }

    private inline fun card(c: Canvas, y: Float, h: Float, body: () -> Unit) {
        rect.set(0f, y, width.toFloat(), y + h)
        path.reset(); path.addRoundRect(rect, h * 0.34f, h * 0.34f, Path.Direction.CW)
        c.save(); c.translate(0f, y); path.offset(0f, -y)
        glass.draw(c, path, h, dark = true, offsetY = y)
        c.restore(); path.offset(0f, y)
        body()
    }

    private fun drawMusic(c: Canvas, y: Float, w: Float, h: Float) {
        val pad = h * 0.16f; val art = h - 2 * pad
        val b: Bitmap? = LauncherNotificationService.mediaArt
        rect.set(pad, y + pad, pad + art, y + pad + art)
        if (b != null) {
            p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                val m = android.graphics.Matrix(); m.setScale(art / b.width, art / b.height); m.postTranslate(rect.left, rect.top); it.setLocalMatrix(m)
            }
            c.drawRoundRect(rect, art * 0.2f, art * 0.2f, p); p.shader = null
        } else { p.color = 0x33FFFFFF; c.drawRoundRect(rect, art * 0.2f, art * 0.2f, p) }
        val tx = rect.right + pad
        val controlsW = h * 2.1f
        val textW = w - tx - controlsW - pad
        tp.typeface = Fonts.medium; tp.color = 0xFFFFFFFF.toInt(); tp.textSize = h * 0.24f
        c.drawText(TextUtils.ellipsize(LauncherNotificationService.mediaTitle ?: "", tp, textW, TextUtils.TruncateAt.END).toString(), tx, y + h * 0.45f, tp)
        tp.typeface = Fonts.regular; tp.color = 0xB3FFFFFF.toInt(); tp.textSize = h * 0.2f
        c.drawText(TextUtils.ellipsize(LauncherNotificationService.mediaArtist ?: "", tp, textW, TextUtils.TruncateAt.END).toString(), tx, y + h * 0.72f, tp)
        val cy = y + h / 2; val bs = h * 0.7f; var x = w - pad - controlsW
        prev.set(x, cy - bs / 2, x + bs, cy + bs / 2); x += bs
        play.set(x, cy - bs / 2, x + bs, cy + bs / 2); x += bs
        next.set(x, cy - bs / 2, x + bs, cy + bs / 2)
        Glyphs.draw(c, Glyphs.G.PREV, prev.centerX(), cy, bs * 0.5f, 0xFFFFFFFF.toInt())
        Glyphs.draw(c, if (LauncherNotificationService.isPlaying) Glyphs.G.PAUSE else Glyphs.G.PLAY, play.centerX(), cy, bs * 0.6f, 0xFFFFFFFF.toInt())
        Glyphs.draw(c, Glyphs.G.NEXT, next.centerX(), cy, bs * 0.5f, 0xFFFFFFFF.toInt())
    }

    private fun drawTimer(c: Canvas, y: Float, w: Float, h: Float) {
        val pad = h * 0.16f; val cy = y + h / 2
        val isTimer = timer()
        val col = if (isTimer) 0xFFFF9F0A.toInt() else 0xFF30D158.toInt()
        val r = h * 0.3f
        Glyphs.draw(c, if (isTimer) Glyphs.G.TIMER else Glyphs.G.STOPWATCH, pad + r, cy, r * 1.5f, col)
        tp.typeface = Fonts.light; tp.color = col; tp.textSize = h * 0.5f; tp.textAlign = Paint.Align.LEFT
        val txt = if (isTimer) (if (LiveActivities.timerRinging) "Time's Up" else LiveActivities.format(LiveActivities.timerRemaining())) else Stopwatch.format(Stopwatch.elapsed())
        c.drawText(txt, pad * 2 + r * 2, cy + tp.textSize * 0.35f, tp)
        val sr = h * 0.3f; val sx = w - pad - sr
        p.color = if (isTimer) 0xFFFF453A.toInt() else 0x40FFFFFF; c.drawCircle(sx, cy, sr, p)
        Glyphs.draw(c, if (isTimer) Glyphs.G.XMARK else Glyphs.G.PAUSE, sx, cy, sr, 0xFFFFFFFF.toInt())
        stop.set(sx - sr * 1.3f, cy - sr * 1.3f, sx + sr * 1.3f, cy + sr * 1.3f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val L = LauncherNotificationService
        when {
            prev.contains(e.x, e.y) -> L.previous(context)
            play.contains(e.x, e.y) -> { L.playPause(context); postDelayed({ invalidate() }, 250) }
            next.contains(e.x, e.y) -> L.next(context)
            rec.contains(e.x, e.y) && recording() -> context.startService(android.content.Intent(context, com.liquidos.launcher.core.ScreenRecordService::class.java).setAction(com.liquidos.launcher.core.ScreenRecordService.ACTION_STOP))
            stop.contains(e.x, e.y) -> if (timer()) LiveActivities.stopTimer() else Stopwatch.toggle()
            else -> return true
        }
        Haptics.tick(this); invalidate(); return true
    }
}
