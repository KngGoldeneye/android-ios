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
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.SystemStateMonitor
import com.liquidos.launcher.core.WeatherRepository
import java.util.Calendar
import java.util.Locale

/**
 * iOS 27 lock-screen date + clock: a small date line above huge, tall Liquid Glass numerals that span almost the
 * whole width (translucent white fill, soft rim and shadow).
 */
class GlassClockView(context: Context) : View(context), SystemStateMonitor.Listener {
    private val date = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val lens = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val lensM = Matrix()
    private val loc = IntArray(2)
    private val cal = Calendar.getInstance()
    /** Tall numerals are stretched vertically (iOS 26+ look); regular keeps the font's own proportions. */
    private val stretch: Float get() = if (Prefs.clockTall) 1.6f else 1.12f
    private val prefListener: (String) -> Unit = { k -> if (k.startsWith("clock_")) { invalidate(); requestLayout() } }
    private val glassListener = object : GlassEngine.Listener { override fun onGlassChanged() = invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); SystemStateMonitor.add(this); Prefs.addListener(prefListener); GlassEngine.add(glassListener)
    }
    override fun onDetachedFromWindow() {
        SystemStateMonitor.remove(this); Prefs.removeListener(prefListener); GlassEngine.remove(glassListener); super.onDetachedFromWindow()
    }
    override fun onSystemStateChanged() = invalidate()

    private fun clockFont() = when (Prefs.clockWeight) { 0 -> Fonts.thin; 1 -> Fonts.light; 3 -> Fonts.medium; 4 -> Fonts.bold; else -> Fonts.regular }

    /** Top and bottom fill colours of the numerals for the chosen colour mode. */
    private fun fillColors(): Pair<Int, Int> = if (Prefs.getBool("clock_focus", false) && com.liquidos.launcher.core.FocusManager.active != null) {
        val f = com.liquidos.launcher.core.FocusManager.active!!.color
        (0xF5 shl 24 or (f and 0xFFFFFF)) to (0xC8 shl 24 or (f and 0xFFFFFF))
    } else when (val c = Prefs.clockColor) {
        Prefs.CLOCK_GLASS -> 0xF5FFFFFF.toInt() to 0x8CFFFFFF.toInt()
        Prefs.CLOCK_WALLPAPER -> GlassEngine.accentLight.let { (0xF5 shl 24 or (it and 0xFFFFFF)) to (0xA0 shl 24 or (it and 0xFFFFFF)) }
        else -> (0xF5 shl 24 or (c and 0xFFFFFF)) to (0xC8 shl 24 or (c and 0xFFFFFF))
    }

    private fun timeText(): String {
        cal.timeInMillis = System.currentTimeMillis()
        return DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
    }

    /** Text size that makes the current time span ~88% of [w]. */
    private fun clockSize(w: Float): Float {
        fill.typeface = clockFont(); fill.textSize = 100f; fill.letterSpacing = -0.02f
        return 100f * (w * 0.88f) / fill.measureText(timeText()).coerceAtLeast(1f)
    }

    /** Height this view needs (px) for a screen [w] px wide. */
    fun desiredHeight(w: Int): Int {
        val ds = w * 0.043f
        return (ds * 1.5f + clockSize(w.toFloat()) * 0.73f * stretch + w * 0.05f).toInt()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val ds = w * 0.043f
        date.color = 0xFFFFFFFF.toInt(); date.alpha = 235; date.typeface = Fonts.regular; date.textAlign = Paint.Align.CENTER
        date.textSize = ds; Typo.apply(date, ds, resources.displayMetrics.density); date.setShadowLayer(dp(2f), 0f, dp(0.5f), 0x33000000)
        val dateBase = ds * 1.05f
        c.drawText(DateFormat.format(when (Prefs.getInt("lock_date_style", 0)) { 1 -> "EEEE d MMMM"; 2 -> "d MMMM"; else -> "EEE MMM d" }, Calendar.getInstance()).toString(), w / 2, dateBase, date)

        val size = clockSize(w)
        val text = timeText()
        val capH = size * 0.73f
        val base = dateBase + ds * 0.5f + capH * stretch
        listOf(fill, rim).forEach { it.typeface = clockFont(); it.textSize = size; it.textAlign = Paint.Align.CENTER; it.letterSpacing = -0.02f }
        fill.style = Paint.Style.FILL
        val (top, bottom) = fillColors()
        fill.shader = android.graphics.LinearGradient(0f, base - capH * stretch, 0f, base, top, bottom, Shader.TileMode.CLAMP)
        fill.setShadowLayer(dp(10f), 0f, dp(3f), 0x33000000)
        rim.style = Paint.Style.STROKE; rim.strokeWidth = maxOf(1.2f, dp(1.1f))
        rim.shader = android.graphics.LinearGradient(0f, base - capH * stretch, 0f, base, 0xCCFFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
        val glassy = Prefs.clockColor == Prefs.CLOCK_GLASS && !A11y.reduceTransparency && GlassEngine.blurred?.isRecycled == false
        c.save(); c.scale(1f, stretch, w / 2, base)
        if (glassy) {
            // real glass numerals: the wallpaper shows (blurred, refracted) through them, lightly tinted, with lit edges
            val b = GlassEngine.blurred!!
            getLocationOnScreen(loc)
            lensM.setScale(GlassEngine.screenW / b.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
            lensM.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
            lensM.postScale(1f, 1f / stretch, w / 2, base)
            lens.typeface = clockFont(); lens.textSize = size; lens.textAlign = Paint.Align.CENTER; lens.letterSpacing = -0.02f
            lens.style = Paint.Style.FILL
            lens.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(lensM) }
            lens.setShadowLayer(dp(12f), 0f, dp(4f), 0x40000000)
            c.drawText(text, w / 2, base, lens)
            lens.clearShadowLayer()
            // white body: brighter at the top, clearer at the bottom
            fill.shader = android.graphics.LinearGradient(0f, base - capH * stretch, 0f, base, 0x8CFFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
            c.drawText(text, w / 2, base, fill)
            rim.strokeWidth = maxOf(1.5f, dp(1.4f))
            rim.shader = android.graphics.LinearGradient(0f, base - capH * stretch, 0f, base, 0xF2FFFFFF.toInt(), 0x80FFFFFF.toInt(), Shader.TileMode.CLAMP)
            c.drawText(text, w / 2, base, rim)
        } else {
            c.drawText(text, w / 2, base, fill)
            fill.clearShadowLayer()
            c.drawText(text, w / 2, base, rim)
        }
        c.restore()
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
        val slot = Prefs.getInt("lock_widget_slot", 0)
        if (slot == 3) return
        val wx = WeatherRepository.current
        val cx1 = if (slot == 1) w * 0.5f else w * 0.27f; val cx2 = if (slot == 2) w * 0.5f else w * 0.73f
        if (slot != 2) {
        p.textSize = h * 0.38f; p.typeface = Fonts.medium
        c.drawText(wx?.let { "${it.temp}°" } ?: "--°", cx1, h * 0.52f, p)
        p.textSize = h * 0.22f; p.typeface = Fonts.regular; p.alpha = 200; Typo.apply(p, p.textSize, resources.displayMetrics.density)
        c.drawText(wx?.let { "H${it.high}° L${it.low}°" } ?: "Weather", cx1, h * 0.80f, p)
        }
        if (slot == 1) return
        val cal = Calendar.getInstance()
        p.alpha = 255; p.typeface = Fonts.bold; p.textSize = h * 0.22f; p.color = 0xFFFF453A.toInt()
        c.drawText(DateFormat.format("EEE", cal).toString().uppercase(Locale.getDefault()), cx2, h * 0.36f, p)
        p.color = 0xFFFFFFFF.toInt(); p.typeface = Fonts.medium; p.textSize = h * 0.40f
        c.drawText(cal.get(Calendar.DAY_OF_MONTH).toString(), cx2, h * 0.78f, p)
        if (slot == 0) { p.color = 0x33FFFFFF; c.drawRect(w / 2 - 0.5f, h * 0.22f, w / 2 + 0.5f, h * 0.78f, p) }
    }
}

/**
 * Face ID island: the resting black pill (same geometry as [IslandView]) expands, scans with the face
 * glyph, morphs into an animated green checkmark and collapses back.
 */
class FaceIdPillView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val face = Path()
    private val check = Path()
    private val partial = Path()
    private val trimmed = Path()
    private var expand = 0f      // 0 pill … 1 expanded
    private var scan = 0f        // face glyph pulse
    private var success = 0f     // 0 face … 1 check drawn
    private var failed = false
    private var anim: ValueAnimator? = null
    private val ease = PathInterpolator(0.32f, 0.72f, 0f, 1f)

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var scanLoop: ValueAnimator? = null
    private var scanStart = 0L
    /** True between [startScan] and [finish]. */
    var scanning = false; private set

    private fun animate(from: Float, to: Float, ms: Long, ip: android.view.animation.Interpolator? = null, step: (Float) -> Unit, done: (() -> Unit)? = null) {
        ValueAnimator.ofFloat(from, to).apply {
            duration = ms; if (ip != null) interpolator = ip
            addUpdateListener { step(it.animatedValue as Float); invalidate() }
            if (done != null) addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { done() } })
            start()
        }
    }

    /** Island opens and the Face ID glyph pulses until [finish] is called (play this the moment the swipe is released). */
    fun startScan() {
        anim?.cancel(); scanLoop?.cancel(); handler.removeCallbacksAndMessages(null)
        scanning = true; failed = false; success = 0f; scanStart = System.currentTimeMillis()
        animate(expand, 1f, 420, android.view.animation.OvershootInterpolator(0.9f), { expand = it })
        scanLoop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { scan = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** Result arrived: glyph becomes a green check (or a red face), then the island collapses and [end] runs. */
    fun finish(succeeded: Boolean, end: () -> Unit) {
        if (!scanning) { end(); return }
        val wait = (800 - (System.currentTimeMillis() - scanStart)).coerceAtLeast(0)
        handler.postDelayed({
            scanning = false; scanLoop?.cancel(); failed = !succeeded
            animate(0f, 1f, 280, null, { success = it }) {
                handler.postDelayed({
                    animate(1f, 0f, 260, ease, { expand = it }) { success = 0f; failed = false; invalidate(); end() }
                }, if (succeeded) 520 else 700)
            }
        }, wait)
    }

    fun playUnlock(succeeded: Boolean, end: () -> Unit) {
        anim?.cancel()
        failed = !succeeded
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1450
            addUpdateListener {
                val t = it.animatedValue as Float
                expand = when { t < 0.2f -> ease.getInterpolation(t / 0.2f); t < 0.8f -> 1f; else -> 1f - ease.getInterpolation((t - 0.8f) / 0.2f) }
                scan = ((t - 0.1f) / 0.35f).coerceIn(0f, 1f)
                success = ((t - 0.45f) / 0.25f).coerceIn(0f, 1f)
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { expand = 0f; success = 0f; invalidate(); end() }
            })
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val base = Island.rect(w, rect)
        val bl = base.left; val br = base.right; val bt = base.top; val bb = base.bottom; val mid = base.centerX()
        // iOS grows the island DOWNWARD so the Face ID glyph sits below the camera hole, never over it
        val extra = w * 0.13f
        val expW = maxOf(br - bl, w * 0.34f)
        val cw = (br - bl) + (expW - (br - bl)) * expand
        val ch = (bb - bt) + extra * expand
        rect.set(mid - cw / 2, bt, mid + cw / 2, bt + ch)
        val r = minOf(ch / 2, w * 0.06f + (bb - bt) * 0.2f * (1f - expand))
        p.color = 0xFF000000.toInt()
        c.drawRoundRect(rect, r, r, p)
        if (expand < 0.55f) return
        val gs = extra * 0.62f
        val cx = mid; val cy = bb + extra * 0.5f + (bt + ch - bb - extra) * 0.5f
        val drawOn = ((expand - 0.55f) / 0.45f).coerceIn(0f, 1f)          // glyph strokes draw themselves in
        // face glyph (cross-fades into the check on success; turns red on failure)
        val faceAlpha = if (failed) 1f else (1f - success * 2f).coerceIn(0f, 1f)
        if (faceAlpha > 0f && drawOn > 0f) {
            buildFace(cx, cy, gs)
            trimmed.reset()
            val pm = PathMeasure(face, false)
            do { val len = pm.length; pm.getSegment(0f, len * drawOn, trimmed, true) } while (pm.nextContour())
            stroke.strokeWidth = gs * 0.075f
            stroke.color = if (failed) 0xFFFF453A.toInt() else 0xFFFFFFFF.toInt()
            stroke.alpha = (faceAlpha * (190 + 65 * kotlin.math.sin(scan * Math.PI * 2).toFloat())).toInt().coerceIn(0, 255)
            c.save(); val sc = 1f - 0.18f * success; c.scale(sc, sc, cx, cy)
            c.drawPath(trimmed, stroke); c.restore()
        }
        if (!failed && success > 0.5f) {
            val t = (success - 0.5f) * 2f
            check.reset()
            check.moveTo(cx - gs * 0.38f, cy + gs * 0.02f); check.lineTo(cx - gs * 0.1f, cy + gs * 0.3f); check.lineTo(cx + gs * 0.4f, cy - gs * 0.28f)
            val pm = PathMeasure(check, false)
            partial.reset(); pm.getSegment(0f, pm.length * t, partial, true)
            stroke.color = 0xFF30D158.toInt(); stroke.alpha = 255
            stroke.strokeWidth = gs * 0.11f
            stroke.setShadowLayer(gs * 0.25f, 0f, 0f, 0x8030D158.toInt())
            val pop = 1f + 0.12f * kotlin.math.sin(t * Math.PI).toFloat()
            c.save(); c.scale(pop, pop, cx, cy); c.drawPath(partial, stroke); c.restore()
            stroke.clearShadowLayer()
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
