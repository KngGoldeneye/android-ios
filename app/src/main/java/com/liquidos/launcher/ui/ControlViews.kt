package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import kotlin.math.hypot

/** A round (or rounded-square) Control Center button: glass when off, solid accent/white when on. */
class CcButton(context: Context, val glyph: Glyphs.G, val onColor: Int = 0xFFFFFFFF.toInt(), val glyphOnColor: Int = 0xFF000000.toInt()) :
    LiquidGlassView(context) {
    var active = false
        set(v) { field = v; invalidate() }
    var label: String? = null
    /** iOS 27 style: a rounded-square tile with the glyph on an inner disc that fills when active. */
    var innerDisc = false
    /** Glyph size as a fraction of the button (lock-screen buttons use a bigger glyph). */
    var glyphScale = 0.42f
    /** A solid brand colour behind the glyph (iOS: red Calculator, blue Camera). */
    var baseColor = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init { glassStyle = STYLE_DARK; isClickable = true }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed); highlight = if (pressed) 0.6f else 0f
        val s = if (pressed) 0.94f else 1f   // spring squish, like iOS interactive glass
        spring(androidx.dynamicanimation.animation.DynamicAnimation.SCALE_X, s, 600f, 0.6f)
        spring(androidx.dynamicanimation.animation.DynamicAnimation.SCALE_Y, s, 600f, 0.6f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (baseColor != 0 && !active) {
            p.color = baseColor
            canvas.drawOval(0f, 0f, w, h, p)
        }
        if (innerDisc) {
            p.color = if (active) onColor else 0x33FFFFFF
            canvas.drawCircle(w / 2, h / 2, minOf(w, h) * 0.34f, p)
            Glyphs.draw(canvas, glyph, w / 2, h / 2, minOf(w, h) * 0.34f, if (active) glyphOnColor else 0xFFFFFFFF.toInt())
            return
        }
        if (active) {
            p.color = onColor
            path.reset()
            if (circle) path.addOval(0f, 0f, w, h, Path.Direction.CW) else path.addRoundRect(RectF(0f, 0f, w, h), cornerRadius, cornerRadius, Path.Direction.CW)
            canvas.drawPath(path, p)
        }
        Glyphs.draw(canvas, glyph, w / 2, h / 2, minOf(w, h) * glyphScale, if (active) glyphOnColor else 0xFFFFFFFF.toInt())
    }
}

/** iOS vertical pill slider (brightness / volume): glass track with a white fill that rises. */
class GlassSlider(context: Context, val glyph: Glyphs.G, val accent: Int = 0xFF8E8E93.toInt()) : LiquidGlassView(context) {
    var value = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float, Boolean) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private var startY = 0f; private var startV = 0f
    /** Fires when the finger rests on the slider for ~0.45 s (Control Center expands it). */
    var onLongPress: (() -> Unit)? = null
    private var longFired = false
    private val longRunnable = Runnable { longFired = true; Haptics.heavy(this); onLongPress?.invoke() }

    init { glassStyle = STYLE_DARK }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cornerRadius = minOf(w, h) * 0.5f
        super.onSizeChanged(w, h, oldw, oldh)
        clip.reset(); clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), cornerRadius, cornerRadius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        canvas.save()
        canvas.clipPath(clip)
        p.color = 0xF2FFFFFF.toInt()
        canvas.drawRect(0f, h * (1f - value), w, h, p)
        canvas.restore()
        val gy = h - w * 0.5f
        Glyphs.draw(canvas, glyph, w / 2, gy, w * 0.34f, if (value * h > h - gy + w * 0.2f) accent else 0xFFFFFFFF.toInt())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = e.y; startV = value; longFired = false
                if (onLongPress != null) postDelayed(longRunnable, 450)
                parent?.requestDisallowInterceptTouchEvent(true); scaleX = 1.04f; scaleY = 1.02f
            }
            MotionEvent.ACTION_MOVE -> {
                if (longFired) return true
                if (kotlin.math.abs(e.y - startY) > 12f) removeCallbacks(longRunnable)
                value = startV + (startY - e.y) / height; onChange?.invoke(value, false)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRunnable); scaleX = 1f; scaleY = 1f
                if (longFired) { longFired = false; return true }
                if (kotlin.math.abs(e.y - startY) < 8f) value = 1f - e.y / height
                onChange?.invoke(value, true)
            }
        }
        return true
    }
}

/**
 * The 2x2 connectivity group (reference: 270px square). Three big discs, Airplane, AirDrop and Wi-Fi, and in the fourth
 * quadrant a 2x2 cluster of small discs: Cellular, Bluetooth, Hotspot, VPN.
 * Toggle indices: 0 airplane · 1 cellular · 2 Wi-Fi · 3 Bluetooth · 4 AirDrop · 5 hotspot · 6 VPN.
 */
class ConnectivityModule(context: Context) : LiquidGlassView(context) {
    data class Toggle(val glyph: Glyphs.G, val color: Int, var on: Boolean = false)
    val toggles = arrayOf(
        Toggle(Glyphs.G.AIRPLANE, 0xFFFF9F0A.toInt()), Toggle(Glyphs.G.CELLULAR, 0xFF30D158.toInt()),
        Toggle(Glyphs.G.WIFI, BLUE), Toggle(Glyphs.G.BLUETOOTH, BLUE),
        Toggle(Glyphs.G.AIRDROP, BLUE, true), Toggle(Glyphs.G.HOTSPOT, 0xFF30D158.toInt()), Toggle(Glyphs.G.VPN, BLUE)
    )
    var onTap: ((Int) -> Unit)? = null
    var onLongPress: ((Int) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pressedIdx = -1
    private val longPress = Runnable { if (pressedIdx >= 0) { Haptics.heavy(this); onLongPress?.invoke(pressedIdx); pressedIdx = -2 } }

    init { glassStyle = STYLE_DARK }

    companion object { const val BLUE = 0xFF1E94FF.toInt() }

    private fun isBig(i: Int) = i == 0 || i == 2 || i == 4
    // centres as fractions of the square: big discs at 0.27 / 0.725, the small cluster around (0.725, 0.725)
    private fun center(i: Int): Pair<Float, Float> {
        val (fx, fy) = when (i) {
            0 -> 0.27f to 0.27f; 4 -> 0.725f to 0.27f; 2 -> 0.27f to 0.725f
            1 -> 0.626f to 0.626f; 3 -> 0.822f to 0.626f; 5 -> 0.626f to 0.822f
            else -> 0.822f to 0.822f
        }
        return width * fx to height * fy
    }
    private fun radius(i: Int) = minOf(width, height) * (if (isBig(i)) 0.1815f else 0.0815f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for ((i, t) in toggles.withIndex()) {
            val (cx, cy) = center(i)
            val r = radius(i) * (if (pressedIdx == i) 0.94f else 1f)
            p.color = if (t.on) t.color else if (isBig(i)) 0x40FFFFFF else 0x30FFFFFF
            canvas.drawCircle(cx, cy, r, p)
            Glyphs.draw(canvas, t.glyph, cx, cy, r * 1.0f, if (t.on || isBig(i)) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt())
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedIdx = toggles.indices.firstOrNull { val (cx, cy) = center(it); hypot(e.x - cx, e.y - cy) < radius(it) * (if (isBig(it)) 1.35f else 1.5f) } ?: -1
                if (pressedIdx >= 0) postDelayed(longPress, 450)
                invalidate(); return pressedIdx >= 0
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (pressedIdx >= 0) { Haptics.tick(this); onTap?.invoke(pressedIdx) }
                pressedIdx = -1; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); pressedIdx = -1; invalidate() }
        }
        return true
    }
}

/** Now Playing card with artwork, title/artist and transport controls. */
class NowPlayingModule(context: Context) : LiquidGlassView(context) {
    var title: String? = null
    var artist: String? = null
    var art: Bitmap? = null
    var playing = false
    var onPrev: (() -> Unit)? = null
    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onOpen: (() -> Unit)? = null
    var onLongPress: (() -> Unit)? = null
    private var longFired = false
    private val longRunnable = Runnable { longFired = true; Haptics.heavy(this); onLongPress?.invoke() }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val m = Matrix()

    init { glassStyle = STYLE_DARK }

    fun update(t: String?, a: String?, b: Bitmap?, isPlaying: Boolean) { title = t; artist = a; art = b; playing = isPlaying; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat(); val pad = w * 0.089f
        val artS = w * 0.348f
        rect.set(pad, pad, pad + artS, pad + artS)
        val b = art
        if (b != null && !b.isRecycled) {
            val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            m.setScale(artS / b.width, artS / b.height); m.postTranslate(pad, pad); sh.setLocalMatrix(m)
            p.shader = sh; canvas.drawRoundRect(rect, artS * 0.18f, artS * 0.18f, p); p.shader = null
        } else {
            p.color = 0x24FFFFFF; canvas.drawRoundRect(rect, artS * 0.18f, artS * 0.18f, p)
        }
        // AirPlay disc, top right
        p.color = 0x30FFFFFF; canvas.drawCircle(w * 0.757f, h * 0.233f, w * 0.1315f, p)
        Glyphs.draw(canvas, Glyphs.G.AIRPLAY, w * 0.757f, h * 0.233f, w * 0.17f, 0xE6FFFFFF.toInt())
        val tx = pad; val maxW = w - pad * 2
        tp.textSize = h * 0.095f; tp.typeface = Fonts.medium
        val hasMedia = title != null
        canvas.drawText(TextUtils.ellipsize(title ?: "Not Playing", tp, maxW, TextUtils.TruncateAt.END).toString(), tx, h * 0.626f, tp)
        tp.typeface = Fonts.regular; tp.color = 0x99FFFFFF.toInt()
        if (hasMedia) canvas.drawText(TextUtils.ellipsize(artist ?: "", tp, maxW, TextUtils.TruncateAt.END).toString(), tx, h * 0.626f + h * 0.1f, tp)
        tp.color = 0xFFFFFFFF.toInt()
        val cy = h * 0.822f
        val s = h * 0.14f
        val dim = if (hasMedia) 0xFFFFFFFF.toInt() else 0x70FFFFFF
        Glyphs.draw(canvas, Glyphs.G.PREV, w * 0.24f, cy, s, dim)
        Glyphs.draw(canvas, if (playing) Glyphs.G.PAUSE else Glyphs.G.PLAY, w * 0.5f, cy, s * 1.25f, 0xFFFFFFFF.toInt())
        Glyphs.draw(canvas, Glyphs.G.NEXT, w * 0.755f, cy, s, dim)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { longFired = false; if (onLongPress != null) postDelayed(longRunnable, 450) }
        if (e.actionMasked == MotionEvent.ACTION_CANCEL) removeCallbacks(longRunnable)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            removeCallbacks(longRunnable)
            if (longFired) { longFired = false; return true }
            Haptics.tick(this)
            if (e.y > height * 0.68f) when {
                e.x < width * 0.37f -> onPrev?.invoke()
                e.x < width * 0.63f -> onPlayPause?.invoke()
                else -> onNext?.invoke()
            } else onOpen?.invoke()
        }
        return true
    }
}

/** iOS UISwitch replica (51x31pt), drawn on canvas. */
class IosSwitch(context: Context) : android.view.View(context) {
    var checked = false
        set(v) { if (field != v) { field = v; animateKnob() } }
    var onChange: ((Boolean) -> Unit)? = null
    private var pos = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = 220; addUpdateListener { pos = it.animatedValue as Float; invalidate() } }

    init {
        isClickable = true
        setOnClickListener { checked = !checked; Haptics.tick(this); onChange?.invoke(checked) }
    }

    fun setCheckedImmediate(v: Boolean) { checked = v; anim.cancel(); pos = if (v) 1f else 0f; invalidate() }
    private fun animateKnob() { anim.setFloatValues(pos, if (checked) 1f else 0f); anim.start() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(dpi(46f), dpi(28f))

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val off = 0xFFE9E9EA.toInt(); val on = 0xFF34C759.toInt()
        p.color = android.animation.ArgbEvaluator().evaluate(pos, off, on) as Int
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        val r = h / 2 - dp(2f)
        val cx = h / 2 + (w - h) * pos
        p.color = 0x26000000; c.drawCircle(cx, h / 2 + dp(1f), r, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(cx, h / 2, r, p)
    }
}

/** iOS horizontal slider (Settings ▸ Liquid Glass). */
class IosSlider(context: Context) : android.view.View(context) {
    var value = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dpi(32f))

    override fun onDraw(c: Canvas) {
        val r = dp(13f); val th = dp(4f)
        val l = r; val rr = width - r; val cy = height / 2f
        val x = l + (rr - l) * value
        p.color = 0xFFE5E5EA.toInt(); c.drawRoundRect(l, cy - th / 2, rr, cy + th / 2, th, th, p)
        p.color = 0xFF0A84FF.toInt(); c.drawRoundRect(l, cy - th / 2, x, cy + th / 2, th, th, p)
        p.color = 0x33000000; c.drawCircle(x, cy + dp(1f), r, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(x, cy, r, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        val r = dp(13f)
        value = (e.x - r) / (width - r * 2)
        onChange?.invoke(value)
        return true
    }
}


/** Wide "Focus" tile: moon on an inner disc plus its label. */
class FocusTile(context: Context) : LiquidGlassView(context) {
    var active = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)

    init { glassStyle = STYLE_DARK; isClickable = true }

    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); highlight = if (pressed) 0.6f else 0f; scaleX = if (pressed) 0.97f else 1f; scaleY = scaleX }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val d = h * 0.286f      // 71px disc on a 124px pill, 26px in from the left edge
        val cx = h * 0.5f
        p.color = if (active) 0xFF5E5CE6.toInt() else 0x33FFFFFF
        canvas.drawCircle(cx, h / 2, d, p)
        Glyphs.draw(canvas, Glyphs.G.MOON, cx, h / 2, d * 1.15f, 0xFFFFFFFF.toInt())
        tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = h * 0.2f
        val tx = cx + d + h * 0.137f
        canvas.drawText("Focus", tx, h / 2 + tp.textSize * 0.35f, tp)
        val chx = tx + tp.measureText("Focus") + h * 0.09f
        Glyphs.draw(canvas, Glyphs.G.CHEVRON_UP, chx, h / 2 - h * 0.05f, h * 0.1f, 0x99FFFFFF.toInt())
        Glyphs.draw(canvas, Glyphs.G.CHEVRON_DOWN, chx, h / 2 + h * 0.05f, h * 0.1f, 0x99FFFFFF.toInt())
    }
}
