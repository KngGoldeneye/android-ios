package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Matrix
import android.text.format.DateFormat
import android.view.View
import android.view.animation.PathInterpolator
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.SystemStateMonitor
import com.liquidos.launcher.core.WeatherRepository
import java.util.Calendar
import java.util.Locale

/** iOS 27.2.1 lock-screen date + clock: 13sp medium date above a 64sp heavy white clock with a soft drop shadow. */
class GlassClockView(context: Context) : View(context), SystemStateMonitor.Listener {
    private val date = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val time = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val cal = Calendar.getInstance()
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity.coerceAtMost(resources.displayMetrics.density * 1.15f)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); SystemStateMonitor.add(this) }
    override fun onDetachedFromWindow() { SystemStateMonitor.remove(this); super.onDetachedFromWindow() }
    override fun onSystemStateChanged() = invalidate()

    /** Height this view needs (px) so date and clock never overlap anything below. */
    fun desiredHeight(): Int = (sp(13f) * 1.3f + dp(4f) + sp(64f) * 0.86f + dp(10f)).toInt()

    override fun onDraw(c: Canvas) {
        cal.timeInMillis = System.currentTimeMillis()
        val w = width.toFloat()
        date.color = 0xFFFFFFFF.toInt(); date.typeface = Fonts.medium; date.textAlign = Paint.Align.CENTER
        date.textSize = sp(13f); date.alpha = 235
        date.setShadowLayer(dp(2f), 0f, dp(0.5f), 0x40000000)
        val dateBase = sp(13f) * 1.05f
        c.drawText(DateFormat.format("EEEE, MMMM d", cal).toString(), w / 2, dateBase, date)

        val t = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
        time.color = 0xFFFFFFFF.toInt(); time.typeface = Fonts.bold; time.textAlign = Paint.Align.CENTER
        time.textSize = sp(64f); time.letterSpacing = -0.02f
        time.setShadowLayer(dp(6f), 0f, dp(2f), 0x40000000)
        val base = dateBase + dp(4f) + sp(64f) * 0.74f
        c.drawText(t, w / 2, base, time)
    }
}

/** One compact glass capsule strip: Weather temperature (left) and Calendar summary (right). */
class LockWidgetRow(context: Context) : View(context), GlassSampler, SystemStateMonitor.Listener {
    private val glass = GlassPainter(this)
    private val path = Path()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wl: () -> Unit = { invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); SystemStateMonitor.add(this); WeatherRepository.add(wl) }
    override fun onDetachedFromWindow() { SystemStateMonitor.remove(this); WeatherRepository.remove(wl); super.onDetachedFromWindow() }
    override fun onSystemStateChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        path.reset(); path.addRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, Path.Direction.CW)
        glass.draw(c, path, h)
        p.style = Paint.Style.FILL; p.color = 0xFFFFFFFF.toInt(); p.textAlign = Paint.Align.CENTER
        val wx = WeatherRepository.current
        val cx1 = w * 0.27f; val cx2 = w * 0.73f
        p.textSize = h * 0.38f; p.typeface = Fonts.medium
        c.drawText(wx?.let { "${it.temp}°" } ?: "--°", cx1, h * 0.52f, p)
        p.textSize = h * 0.22f; p.typeface = Fonts.regular; p.alpha = 200
        c.drawText(wx?.let { "H${it.high}° L${it.low}°" } ?: "Weather", cx1, h * 0.80f, p)
        val cal = Calendar.getInstance()
        p.alpha = 255; p.typeface = Fonts.bold; p.textSize = h * 0.22f; p.color = 0xFFFF453A.toInt()
        c.drawText(DateFormat.format("EEE", cal).toString().uppercase(Locale.getDefault()), cx2, h * 0.36f, p)
        p.color = 0xFFFFFFFF.toInt(); p.typeface = Fonts.medium; p.textSize = h * 0.40f
        c.drawText(cal.get(Calendar.DAY_OF_MONTH).toString(), cx2, h * 0.78f, p)
        p.color = 0x33FFFFFF; c.drawRect(w / 2 - 0.5f, h * 0.22f, w / 2 + 0.5f, h * 0.78f, p)
    }
}

/**
 * Face ID pill: a black capsule at the top edge that expands into a rounded square, scans with the
 * face glyph, then morphs into an animated green checkmark and collapses back.
 */
class FaceIdPillView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val face = Path()
    private val check = Path()
    private val partial = Path()
    private var expand = 0f      // 0 pill … 1 square
    private var scan = 0f        // face glyph pulse
    private var success = 0f     // 0 face … 1 check drawn
    private var failed = false
    private var anim: ValueAnimator? = null
    private val ease = PathInterpolator(0.32f, 0.72f, 0f, 1f)

    init { alpha = 0f }

    fun playUnlock(succeeded: Boolean, end: () -> Unit) {
        anim?.cancel()
        failed = !succeeded
        alpha = 1f
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1250
            addUpdateListener {
                val t = it.animatedValue as Float
                expand = when { t < 0.22f -> ease.getInterpolation(t / 0.22f); t < 0.8f -> 1f; else -> 1f - ease.getInterpolation((t - 0.8f) / 0.2f) }
                scan = ((t - 0.1f) / 0.35f).coerceIn(0f, 1f)
                success = ((t - 0.42f) / 0.25f).coerceIn(0f, 1f)
                alpha = if (t > 0.92f) 1f - (t - 0.92f) / 0.08f else 1f
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { alpha = 0f; end() }
            })
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val pillW = w * 0.30f; val pillH = w * 0.075f
        val sq = w * 0.30f
        val cw = pillW + (sq - pillW) * expand
        val ch = pillH + (sq - pillH) * expand
        val top = w * 0.025f
        rect.set(w / 2 - cw / 2, top, w / 2 + cw / 2, top + ch)
        val r = pillH / 2 + (sq * 0.28f - pillH / 2) * expand
        p.color = 0xFF000000.toInt()
        c.drawRoundRect(rect, r, r, p)
        if (expand < 0.6f) return
        val gs = sq * 0.46f
        val cx = rect.centerX(); val cy = rect.centerY()
        stroke.strokeWidth = gs * 0.075f
        if (success <= 0f || failed) {
            buildFace(cx, cy, gs)
            stroke.color = if (failed && success > 0f) 0xFFFF453A.toInt() else 0xFFFFFFFF.toInt()
            stroke.alpha = (180 + 75 * kotlin.math.sin(scan * Math.PI * 2).toFloat()).toInt().coerceIn(0, 255)
            c.drawPath(face, stroke)
        } else {
            check.reset()
            check.moveTo(cx - gs * 0.38f, cy + gs * 0.02f); check.lineTo(cx - gs * 0.1f, cy + gs * 0.3f); check.lineTo(cx + gs * 0.4f, cy - gs * 0.28f)
            val pm = PathMeasure(check, false)
            partial.reset(); pm.getSegment(0f, pm.length * success, partial, true)
            stroke.color = 0xFF30D158.toInt(); stroke.alpha = 255
            stroke.strokeWidth = gs * 0.11f
            c.drawPath(partial, stroke)
        }
    }

    private fun buildFace(cx: Float, cy: Float, s: Float) {
        face.reset()
        val h = s / 2; val k = s * 0.22f
        // corner brackets
        face.moveTo(cx - h, cy - h + k); face.lineTo(cx - h, cy - h); face.lineTo(cx - h + k, cy - h)
        face.moveTo(cx + h - k, cy - h); face.lineTo(cx + h, cy - h); face.lineTo(cx + h, cy - h + k)
        face.moveTo(cx - h, cy + h - k); face.lineTo(cx - h, cy + h); face.lineTo(cx - h + k, cy + h)
        face.moveTo(cx + h - k, cy + h); face.lineTo(cx + h, cy + h); face.lineTo(cx + h, cy + h - k)
        // eyes, nose, smile
        face.moveTo(cx - s * 0.17f, cy - s * 0.14f); face.lineTo(cx - s * 0.17f, cy - s * 0.06f)
        face.moveTo(cx + s * 0.17f, cy - s * 0.14f); face.lineTo(cx + s * 0.17f, cy - s * 0.06f)
        face.moveTo(cx + s * 0.02f, cy - s * 0.12f); face.lineTo(cx + s * 0.02f, cy + s * 0.04f); face.lineTo(cx - s * 0.04f, cy + s * 0.04f)
        face.moveTo(cx - s * 0.16f, cy + s * 0.15f); face.quadTo(cx, cy + s * 0.27f, cx + s * 0.16f, cy + s * 0.15f)
    }
}
