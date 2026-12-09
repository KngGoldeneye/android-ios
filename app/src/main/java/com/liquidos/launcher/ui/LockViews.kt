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

/** The iOS 27 lock-screen clock: tall numerals made of Liquid Glass (refracted wallpaper + specular rim). */
class GlassClockView(context: Context) : View(context), GlassSampler, SystemStateMonitor.Listener {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val date = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val m = Matrix()
    private val loc = IntArray(2)
    private val cal = Calendar.getInstance()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); SystemStateMonitor.add(this) }
    override fun onDetachedFromWindow() { SystemStateMonitor.remove(this); super.onDetachedFromWindow() }
    override fun onSystemStateChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        cal.timeInMillis = System.currentTimeMillis()
        val w = width.toFloat(); val h = height.toFloat()
        // date line (above the clock, like iOS)
        date.color = 0xF2FFFFFF.toInt(); date.typeface = Fonts.medium; date.textAlign = Paint.Align.CENTER
        date.textSize = h * 0.11f
        date.setShadowLayer(dp(2f), 0f, dp(0.5f), 0x33000000)
        c.drawText(DateFormat.format("EEE d MMMM", cal).toString(), w / 2, h * 0.13f, date)

        val time = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
        val size = h * 0.62f
        listOf(fill, tint, rim).forEach { it.textSize = size; it.typeface = Fonts.medium; it.textAlign = Paint.Align.CENTER; it.letterSpacing = -0.02f }
        rim.strokeWidth = maxOf(1f, dp(1.1f))
        val baseline = h * 0.86f
        val stretch = 1.22f
        c.save()
        c.scale(1f, stretch, w / 2, baseline)
        // glass body: the sharp wallpaper, offset (refraction) and brightened
        GlassEngine.wallpaper?.takeIf { !it.isRecycled }?.let { wp ->
            getLocationOnScreen(loc)
            val sh = BitmapShader(wp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            m.setTranslate(-loc[0].toFloat() - dp(6f), -loc[1].toFloat() - dp(10f))
            m.postScale(1f, 1f / stretch, 0f, baseline)
            sh.setLocalMatrix(m)
            fill.shader = sh
            c.drawText(time, w / 2, baseline, fill)
        }
        tint.shader = android.graphics.LinearGradient(0f, baseline - size, 0f, baseline, 0x80FFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
        c.drawText(time, w / 2, baseline, tint)
        rim.shader = android.graphics.LinearGradient(0f, baseline - size, 0f, baseline, 0xCCFFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
        c.drawText(time, w / 2, baseline, rim)
        c.restore()
    }
}

/** Three compact circular glass widgets: battery ring, temperature, date. */
class LockWidgetRow(context: Context) : View(context), GlassSampler, SystemStateMonitor.Listener {
    private val glass = GlassPainter(this)
    private val path = Path()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val wl: () -> Unit = { invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); SystemStateMonitor.add(this); WeatherRepository.add(wl) }
    override fun onDetachedFromWindow() { SystemStateMonitor.remove(this); WeatherRepository.remove(wl); super.onDetachedFromWindow() }
    override fun onSystemStateChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        val d = height * 0.9f
        val gap = d * 0.28f
        var x = width / 2f - d * 1.5f - gap
        val cy = height / 2f
        for (i in 0..2) {
            path.reset(); path.addCircle(x + d / 2, cy, d / 2, Path.Direction.CW)
            glass.draw(c, path, height.toFloat())
            val cx = x + d / 2
            p.textAlign = Paint.Align.CENTER; p.color = 0xFFFFFFFF.toInt(); p.style = Paint.Style.FILL
            when (i) {
                0 -> {
                    val s = SystemStateMonitor
                    p.style = Paint.Style.STROKE; p.strokeWidth = d * 0.08f; p.strokeCap = Paint.Cap.ROUND
                    p.color = 0x40FFFFFF; c.drawCircle(cx, cy, d * 0.34f, p)
                    p.color = if (s.charging) 0xFF30D158.toInt() else 0xFFFFFFFF.toInt()
                    rect.set(cx - d * 0.34f, cy - d * 0.34f, cx + d * 0.34f, cy + d * 0.34f)
                    c.drawArc(rect, -90f, 3.6f * s.batteryLevel, false, p)
                    p.style = Paint.Style.FILL; p.color = 0xFFFFFFFF.toInt(); p.textSize = d * 0.26f; p.typeface = Fonts.medium
                    c.drawText("${s.batteryLevel}", cx, cy + d * 0.09f, p)
                }
                1 -> {
                    val wx = WeatherRepository.current
                    p.textSize = d * 0.32f; p.typeface = Fonts.medium
                    c.drawText(wx?.let { "${it.temp}°" } ?: "--°", cx, cy + d * 0.05f, p)
                    p.textSize = d * 0.15f; p.typeface = Fonts.regular; p.color = 0xCCFFFFFF.toInt()
                    c.drawText(wx?.let { "${it.high}° ${it.low}°" } ?: "", cx, cy + d * 0.28f, p)
                }
                2 -> {
                    val cal = Calendar.getInstance()
                    p.textSize = d * 0.15f; p.typeface = Fonts.bold; p.color = 0xFFFFFFFF.toInt()
                    c.drawText(DateFormat.format("EEE", cal).toString().uppercase(Locale.getDefault()), cx, cy - d * 0.08f, p)
                    p.textSize = d * 0.34f; p.typeface = Fonts.medium
                    c.drawText(cal.get(Calendar.DAY_OF_MONTH).toString(), cx, cy + d * 0.25f, p)
                }
            }
            x += d + gap
        }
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
