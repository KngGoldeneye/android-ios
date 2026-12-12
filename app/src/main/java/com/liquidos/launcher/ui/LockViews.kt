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
 * Tall uniform-stroke lock-screen numerals: each digit is a centre-line in a normalised 0..1 box (SVG path data,
 * shared with the browser preview). The box is scaled to the cell, then stroked with one constant width, so
 * every stem and bowl has the same weight like the real iOS clock.
 */
object TallDigits {
    private val paths = mapOf(
        '0' to "M0,.2 C0,.06 .2,0 .5,0 C.8,0 1,.06 1,.2 L1,.8 C1,.94 .8,1 .5,1 C.2,1 0,.94 0,.8 Z",
        '1' to "M1,-.049 L1,1.049",      // the stem only; the flag is a thinner polygon added in build()
        '2' to "M0,.125 C0,.035 .22,0 .5,0 C.78,0 1,.035 1,.125 C1,.34 .3,.66 0,1 L1,1",
        '3' to "M0,.125 C0,.035 .22,0 .5,0 C.78,0 1,.035 1,.125 L1,.31 C1,.4 .85,.46 .42,.46 C.88,.46 1,.54 1,.65 L1,.875 C1,.965 .78,1 .5,1 C.22,1 0,.965 0,.875",
        '4' to "M.64,1.049 L.64,-.049 L0,.78 L1,.78",
        '5' to "M1,0 L.05,0 L.05,.44 C.22,.405 .4,.39 .55,.39 C.85,.39 1,.5 1,.68 L1,.875 C1,.965 .78,1 .5,1 C.22,1 0,.965 0,.875",
        '6' to "M.94,.12 C.94,.035 .76,0 .5,0 C.22,0 0,.035 0,.125 L0,.875 C0,.965 .22,1 .5,1 C.78,1 1,.965 1,.875 L1,.5 C1,.41 .8,.38 .5,.38 C.2,.38 0,.41 0,.5",
        '7' to "M0,0 L1,0 L.47,.8 C.42,.93 .4,.94 .4,1.049",
        '8' to "M0,.14 C0,.04 .2,0 .5,0 C.8,0 1,.04 1,.14 L1,.3 C1,.4 .8,.46 .5,.46 C.2,.46 0,.4 0,.3 Z M0,.62 C0,.52 .2,.46 .5,.46 C.8,.46 1,.52 1,.62 L1,.86 C1,.96 .8,1 .5,1 C.2,1 0,.96 0,.86 Z",
        '9' to "M.06,.88 C.06,.965 .24,1 .5,1 C.78,1 1,.965 1,.875 L1,.125 C1,.035 .78,0 .5,0 C.22,0 0,.035 0,.125 L0,.5 C0,.59 .2,.62 .5,.62 C.8,.62 1,.59 1,.5"
    )
    private val ry = 0.107f

    class Result(val outline: Path, val capH: Float)

    fun build(text: String, w: Float): Result {
        val sw = w * 0.062f; val ch = w * 0.70f
        val cw = w * 0.21f; val c1 = w * 0.14f; val cc = w * 0.07f; val gap = w * 0.028f
        val cells = text.map { it to (if (it == ':') cc else if (it == '1') c1 else if (it == '4') w * 0.235f else cw) }
        var total = cells.sumOf { it.second.toDouble() }.toFloat() + gap * (cells.size - 1)
        val k = minOf(1f, 0.78f * w / total); total *= k
        var x = -total / 2f
        val centre = Path(); val dots = Path()      // dots also carries the colons' circles and the 1's flag (filled shapes)
        val m = android.graphics.Matrix()
        for ((c, cellW) in cells) {
            val cwK = cellW * k
            if (c == ':') {
                for (f in floatArrayOf(0.33f, 0.72f)) dots.addCircle(x + cwK / 2f, f * ch, sw * 0.58f, Path.Direction.CW)
            } else paths[c]?.let { d ->
                val p = androidx.core.graphics.PathParser.createPathFromPathData(d)
                m.reset(); m.setScale(cwK - sw, ch - sw); m.postTranslate(x + sw / 2f, sw / 2f)
                p.transform(m); centre.addPath(p)
                if (c == '1') {
                    // the flag: a thin parallelogram from the top-left corner of the stem, down and to the left (like the iOS 1), thinner than the stem and sitting high
                    val xl = x + cwK - sw                    // the stem's left edge (its centre line is at the cell's right edge less half a stroke)
                    val yT = -0.049f * (ch - sw) + sw / 2f   // the stem's top
                    val len = sw * 1.18f; val drop = len * 0.92f; val tv = sw * 0.82f
                    dots.moveTo(xl, yT); dots.lineTo(xl - len, yT + drop); dots.lineTo(xl - len, yT + drop + tv); dots.lineTo(xl, yT + tv); dots.close()
                }
            }
            x += cwK + gap * k
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = sw; strokeCap = Paint.Cap.BUTT; strokeJoin = Paint.Join.MITER; strokeMiter = 1.6f }
        val out = Path(); stroke.getFillPath(centre, out); out.addPath(dots)
        // A stroked outline is made of overlapping pieces where strokes meet or cross (the crossbar of the 4, the flag of the 1, the corner of the 5).
        // Drawn as a rim, each piece showed its own edge inside the digit and the real outer edge was missing in places. Merging them leaves one clean outline.
        val clean = Path()
        val merged = clean.op(out, out, Path.Op.UNION)
        val result = if (merged) clean else out
        result.offset(0f, -ch)      // GlassClockView draws with the baseline at y = 0, digits rising above it
        return Result(result, ch)
    }
}

/**
 * iOS 27 lock-screen date + clock: a small date line above huge, very tall Liquid Glass numerals (about 64% of the
 * width wide and 68% of the width tall, like the real Lock Screen). The glyph outlines are squeezed horizontally,
 * then widened again by a horizontal union so the stems keep the weight of a tall condensed face.
 */
class GlassClockView(context: Context) : View(context), SystemStateMonitor.Listener {
    private val date = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lens = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensM = Matrix()
    // the extra glass layers: the backdrop bent and brightened along the edges, an inner shade, a bright inner edge, a diagonal sheen and a liquid highlight along the top
    private val edgeLens = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgeM = Matrix()
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hiEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topHi = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensCF = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(1.1f, 0f, 0f, 0f, 10f, 0f, 1.1f, 0f, 0f, 10f, 0f, 0f, 1.12f, 0f, 14f, 0f, 0f, 0f, 1f, 0f)))
    private val edgeCF = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(1.18f, 0f, 0f, 0f, 16f, 0f, 1.18f, 0f, 0f, 16f, 0f, 0f, 1.2f, 0f, 22f, 0f, 0f, 0f, 1f, 0f)))
    private val loc = IntArray(2)
    private val measure = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val cal = Calendar.getInstance()
    private val prefListener: (String) -> Unit = { k -> if (k.startsWith("clock_")) { geo = null; invalidate(); requestLayout() } }
    private val glassListener = object : GlassEngine.Listener { override fun onGlassChanged() = invalidate() }

    /** Numerals as one outline: ink bottom on y = 0 (the baseline), centred on x = 0. */
    private class Geo(val key: String, val path: Path, val capH: Float)
    private var geo: Geo? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); SystemStateMonitor.add(this); Prefs.addListener(prefListener); GlassEngine.add(glassListener)
    }
    override fun onDetachedFromWindow() {
        SystemStateMonitor.remove(this); Prefs.removeListener(prefListener); GlassEngine.remove(glassListener); super.onDetachedFromWindow()
    }
    override fun onSystemStateChanged() = invalidate()

    private fun clockFont() = if (Prefs.clockTall) (if (Prefs.clockWeight <= 1) Fonts.medium else Fonts.bold) else when (Prefs.clockWeight) { 0 -> Fonts.thin; 1 -> Fonts.light; 3 -> Fonts.medium; 4 -> Fonts.bold; else -> Fonts.regular }

    /** Top / middle / bottom fill colours of the numerals for the chosen colour mode. */
    private fun fillColors(): IntArray = if (Prefs.getBool("clock_focus", false) && com.liquidos.launcher.core.FocusManager.active != null) {
        val f = com.liquidos.launcher.core.FocusManager.active!!.color
        intArrayOf((0xF5 shl 24) or (f and 0xFFFFFF), (0xDC shl 24) or (f and 0xFFFFFF), (0xB4 shl 24) or (f and 0xFFFFFF))
    } else when (val c = Prefs.clockColor) {
        // iOS 27 glass: bright cream-white on top, letting the wallpaper show through lower down
        Prefs.CLOCK_GLASS -> intArrayOf(0xF8FFFCF5.toInt(), 0xC8FFFAF0.toInt(), 0x99FFF8EC.toInt())
        Prefs.CLOCK_WALLPAPER -> GlassEngine.accentLight.let { intArrayOf((0xF0 shl 24) or (it and 0xFFFFFF), (0xB8 shl 24) or (it and 0xFFFFFF), (0x90 shl 24) or (it and 0xFFFFFF)) }
        else -> intArrayOf((0xF0 shl 24) or (c and 0xFFFFFF), (0xDC shl 24) or (c and 0xFFFFFF), (0xB4 shl 24) or (c and 0xFFFFFF))
    }

    private fun timeText(): String {
        cal.timeInMillis = System.currentTimeMillis()
        return DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
    }

    private fun geometry(w: Float): Geo {
        val text = timeText()
        val tall = Prefs.clockTall
        val key = "$text|${w.toInt()}|$tall|${Prefs.clockWeight}"
        geo?.let { if (it.key == key) return it }
        if (tall) return TallDigits.build(text, w).let { Geo(key, it.outline, it.capH) }.also { geo = it }
        measure.typeface = clockFont(); measure.textSize = 100f; measure.letterSpacing = 0f
        val raw = Path(); measure.getTextPath(text, 0, text.length, 0f, 0f, raw)
        val ink = RectF(); raw.computeBounds(ink, true)
        val targetW = w * (if (tall) 0.64f else 0.88f)
        val inkW = ink.width().coerceAtLeast(1f); val inkH = ink.height().coerceAtLeast(1f)
        // horizontal dilation (px) that restores stem weight after the squeeze; heavier weights get more
        val capGuess = if (tall) w * 0.68f else inkH * (targetW / inkW) * 1.12f
        val grow = if (tall) capGuess * (0.026f + 0.005f * Prefs.clockWeight) else 0f
        val sx = (targetW - 2f * grow) / inkW
        val capH = if (tall) w * 0.68f else inkH * sx * 1.12f
        val sy = capH / inkH
        val m = Matrix(); m.postTranslate(-ink.centerX(), -ink.bottom); m.postScale(sx, sy)
        val squeezed = Path(); raw.transform(m, squeezed)
        val out = Path(squeezed)
        if (grow > 0f) {
            val shifted = Path()
            for (i in -4..4) {
                if (i == 0) continue
                shifted.reset(); shifted.addPath(squeezed, grow * i / 4f, 0f)
                out.op(shifted, Path.Op.UNION)
            }
        }
        return Geo(key, out, capH).also { geo = it }
    }

    /** Height this view needs (px) for a screen [w] px wide. */
    fun desiredHeight(w: Int): Int {
        val wf = w.toFloat()
        return (baseY(wf, geometry(wf).capH) + wf * 0.03f).toInt()
    }

    /** Where the date line and the numerals sit inside this view (the Lock Screen edit mode outlines them). */
    fun dateRect(): RectF { val w = width.toFloat(); return RectF(w * 0.27f, w * 0.045f, w * 0.73f, dateBase(w) + w * 0.016f) }
    fun digitsRect(): RectF {
        val w = width.toFloat(); val g = geometry(w); val base = baseY(w, g.capH)
        val half = w * (if (Prefs.clockTall) 0.34f else 0.44f)
        return RectF(w / 2f - half, base - g.capH - w * 0.02f, w / 2f + half, base + w * 0.02f)
    }

    private fun dateSize(w: Float) = w * 0.043f
    private fun dateBase(w: Float) = w * 0.05f + dateSize(w)
    private fun baseY(w: Float, capH: Float) = dateBase(w) + w * 0.045f + capH

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val ds = dateSize(w)
        date.color = 0xFFFFFFFF.toInt(); date.alpha = 240; date.typeface = Fonts.medium; date.textAlign = Paint.Align.CENTER
        date.textSize = ds; Typo.apply(date, ds, resources.displayMetrics.density); date.setShadowLayer(dp(2f), 0f, dp(0.5f), 0x2E000000)
        c.drawText(DateFormat.format(when (Prefs.getInt("lock_date_style", 0)) { 1 -> "EEEE d MMMM"; 2 -> "d MMMM"; else -> "EEE MMM d" }, Calendar.getInstance()).toString(), w / 2, dateBase(w), date)

        val g = geometry(w)
        val base = baseY(w, g.capH)
        val top = base - g.capH
        c.save(); c.translate(w / 2, base)
        fill.style = Paint.Style.FILL
        val glassy = Prefs.clockColor == Prefs.CLOCK_GLASS && !A11y.reduceTransparency && GlassEngine.blurred?.isRecycled == false
        val gradTop = top - base
        if (glassy) {
            // real glass numerals: the wallpaper shows (blurred, refracted) through them, with lit edges
            val b = GlassEngine.blurred!!
            getLocationOnScreen(loc)
            lensM.setScale(GlassEngine.screenW / b.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
            lensM.postTranslate(-loc[0].toFloat() - w / 2, -loc[1].toFloat() - base)
            lensM.postScale(1.08f, 1.08f, 0f, -g.capH / 2f)      // slight magnification: the glass refracts what is behind it
            lens.style = Paint.Style.FILL
            lens.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(lensM) }
            lens.colorFilter = lensCF                    // a touch brighter and more saturated than the wallpaper behind it, like clear glass
            lens.setShadowLayer(dp(14f), 0f, dp(4f), 0x40000000)
            c.drawPath(g.path, lens)
            lens.clearShadowLayer()
        }
        // clear glass: only a thin warm tint over the lens; solid colours keep the stronger fill
        fill.shader = android.graphics.LinearGradient(0f, gradTop, 0f, 0f,
            if (glassy) intArrayOf(0x52FFFAF0, 0x30FFF8EC, 0x1AFFF6E8) else fillColors(),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        if (!glassy) fill.setShadowLayer(dp(14f), 0f, dp(4f), 0x30000000)
        c.drawPath(g.path, fill)
        fill.clearShadowLayer()
        val hi = Prefs.clockHighlights
        if (glassy) {
            val b = GlassEngine.blurred!!
            c.save(); c.clipPath(g.path)
            // 1. refraction: along the edges the backdrop is bent in (magnified more) and brightened
            edgeM.setScale(GlassEngine.screenW / b.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
            edgeM.postTranslate(-loc[0].toFloat() - w / 2, -loc[1].toFloat() - base)
            edgeM.postScale(1.3f, 1.3f, 0f, -g.capH / 2f)
            edgeLens.style = Paint.Style.STROKE; edgeLens.strokeWidth = w * 0.014f; edgeLens.strokeJoin = Paint.Join.ROUND
            edgeLens.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(edgeM) }
            edgeLens.colorFilter = edgeCF; edgeLens.alpha = 210
            if (hi) c.drawPath(g.path, edgeLens)
            // 2. a soft shade just inside the lower-right edges
            shade.style = Paint.Style.STROKE; shade.strokeWidth = w * 0.029f; shade.strokeJoin = Paint.Join.ROUND
            shade.shader = android.graphics.LinearGradient(-w / 2f, gradTop, w / 2f, 0f, intArrayOf(0x00000000, 0x00000000, 0x2E201848, 0x42201848), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(g.path, shade)
            // 3. a bright inner edge, strongest on the top-left and bottom-right
            hiEdge.style = Paint.Style.STROKE; hiEdge.strokeWidth = w * 0.0085f; hiEdge.strokeJoin = Paint.Join.ROUND
            hiEdge.shader = android.graphics.LinearGradient(-w / 2f, gradTop, w / 2f, 0f, intArrayOf(0xE6FFFFFF.toInt(), 0x66FFFFFF, 0x52FFFFFF, 0xCCFFFFFF.toInt()), floatArrayOf(0f, 0.32f, 0.66f, 1f), Shader.TileMode.CLAMP)
            if (hi) c.drawPath(g.path, hiEdge)
            // 4. a diagonal sheen across the numerals, and a liquid highlight along their top
            sheen.style = Paint.Style.FILL
            sheen.shader = android.graphics.LinearGradient(-w * 0.45f, gradTop, w * 0.2f, gradTop * 0.15f, intArrayOf(0x00FFFFFF, 0x2AFFFFFF, 0x00FFFFFF), floatArrayOf(0.25f, 0.45f, 0.62f), Shader.TileMode.CLAMP)
            if (hi) c.drawPath(g.path, sheen)
            topHi.style = Paint.Style.FILL
            topHi.shader = android.graphics.LinearGradient(0f, gradTop, 0f, gradTop + g.capH * 0.34f, intArrayOf(0x4DFFFFFF, 0x14FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            if (hi) c.drawPath(g.path, topHi)
            c.restore()
        }
        if (hi) {
        rim.style = Paint.Style.STROKE; rim.strokeWidth = maxOf(1.1f, dp(1.0f)); rim.strokeJoin = Paint.Join.ROUND
        // diagonal specular: brightest on the top-left and bottom-right edges, like light catching real glass
        rim.shader = android.graphics.LinearGradient(-w / 2f, gradTop, w / 2f, 0f, intArrayOf(0xFFFFFFFF.toInt(), 0xC8FFFFFF.toInt(), 0xB0FFFFFF.toInt(), 0xF2FFFFFF.toInt()), floatArrayOf(0f, 0.3f, 0.68f, 1f), Shader.TileMode.CLAMP)
        // soft outer glow, then the crisp bright rim on top
        rim.setShadowLayer(dp(5f), 0f, 0f, 0x80FFF6E4.toInt())
        c.drawPath(g.path, rim)
        rim.clearShadowLayer()
        c.drawPath(g.path, rim)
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
