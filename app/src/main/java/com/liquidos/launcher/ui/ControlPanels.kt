package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.LiveActivities
import kotlin.math.max
import kotlin.math.min

/** Long-press expansion of the Connectivity module: one labelled row per radio (also page 2 of Control Center). */
class ConnPanelView(context: Context) : LiquidGlassView(context) {
    class Row(val glyph: Glyphs.G, val title: String, val color: Int, var on: Boolean = false)
    val rows = arrayOf(
        Row(Glyphs.G.AIRPLANE, "Airplane Mode", 0xFFFF9F0A.toInt()), Row(Glyphs.G.CELLULAR, "Mobile Data", 0xFF30D158.toInt()),
        Row(Glyphs.G.WIFI, "Wi-Fi", 0xFF0A84FF.toInt()), Row(Glyphs.G.BLUETOOTH, "Bluetooth", 0xFF0A84FF.toInt())
    )
    var onTap: ((Int) -> Unit)? = null
    var onLong: ((Int) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var down = -1
    private var fired = false
    private val long = Runnable { if (down >= 0) { fired = true; Haptics.heavy(this); onLong?.invoke(down) } }

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.1f; super.onSizeChanged(w, h, oldw, oldh) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat(); val rh = h / rows.size
        for ((i, r) in rows.withIndex()) {
            val cy = rh * (i + 0.5f); val rad = rh * 0.3f; val cx = w * 0.07f + rad
            p.color = if (r.on) r.color else 0x40FFFFFF
            canvas.drawCircle(cx, cy, rad * (if (down == i) 0.94f else 1f), p)
            Glyphs.draw(canvas, r.glyph, cx, cy, rad * 1.05f, 0xFFFFFFFF.toInt())
            val tx = cx + rad + w * 0.05f
            tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = rh * 0.2f
            canvas.drawText(r.title, tx, cy - rh * 0.02f, tp)
            tp.color = 0x99FFFFFF.toInt(); tp.typeface = Fonts.regular; tp.textSize = rh * 0.16f
            canvas.drawText(if (r.on) "On" else "Off", tx, cy + rh * 0.2f, tp)
            if (i > 0) { p.color = 0x22FFFFFF; canvas.drawRect(w * 0.07f, rh * i - 0.5f, w * 0.93f, rh * i + 0.5f, p) }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = (e.y / (height / rows.size.toFloat())).toInt().coerceIn(0, rows.size - 1); fired = false; postDelayed(long, 450); invalidate() }
            MotionEvent.ACTION_UP -> { removeCallbacks(long); if (!fired && down >= 0) { Haptics.tick(this); onTap?.invoke(down) }; down = -1; invalidate() }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(long); down = -1; invalidate() }
        }
        return true
    }
}

/** Long-press expansion of the Timer button: pick a duration, start it, and watch it count down (shown in the Island). */
class TimerPanelView(context: Context) : LiquidGlassView(context) {
    private val presets = longArrayOf(60_000, 300_000, 600_000, 900_000, 1_800_000, 3_600_000)
    private val labels = arrayOf("1 min", "5 min", "10 min", "15 min", "30 min", "1 hr")
    private var selected = 1
    var onStarted: (() -> Unit)? = null
    private val orange = 0xFFFF9F0A.toInt()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val chips = Array(6) { RectF() }
    private val action = RectF()
    private val listener: () -> Unit = { invalidate() }
    private val tick = object : Runnable { override fun run() { invalidate(); postDelayed(this, 250) } }

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.1f; super.onSizeChanged(w, h, oldw, oldh) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); LiveActivities.add(listener); post(tick) }
    override fun onDetachedFromWindow() { LiveActivities.remove(listener); removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val active = LiveActivities.timerActive
        tp.textAlign = Paint.Align.CENTER
        tp.color = 0xB3FFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = h * 0.058f
        canvas.drawText("Timer", w / 2, h * 0.11f, tp)
        tp.color = orange; tp.typeface = Fonts.light; tp.textSize = h * 0.15f
        val text = if (LiveActivities.timerRinging) "Time's Up" else LiveActivities.format(if (active) LiveActivities.timerRemaining() else presets[selected])
        canvas.drawText(text, w / 2, h * 0.30f, tp)
        if (!active) {
            val pad = w * 0.07f; val gap = w * 0.04f
            val cw = (w - pad * 2 - gap * 2) / 3f; val ch = h * 0.115f
            for (i in 0 until 6) {
                val col = i % 3; val row = i / 3
                val l = pad + col * (cw + gap); val t = h * 0.4f + row * (ch + gap)
                chips[i].set(l, t, l + cw, t + ch)
                p.color = if (i == selected) orange else 0x38FFFFFF
                canvas.drawRoundRect(chips[i], ch / 2, ch / 2, p)
                tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = ch * 0.38f
                canvas.drawText(labels[i], chips[i].centerX(), chips[i].centerY() - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2, tp)
            }
        } else for (c in chips) c.setEmpty()
        val r = h * 0.075f; val cy = h * 0.87f
        action.set(w / 2 - r, cy - r, w / 2 + r, cy + r)
        p.color = if (active) 0xFFFF453A.toInt() else 0xFF30D158.toInt()
        canvas.drawCircle(w / 2, cy, r, p)
        Glyphs.draw(canvas, if (active) Glyphs.G.XMARK else Glyphs.G.PLAY, w / 2, cy, r * 1.0f, 0xFFFFFFFF.toInt())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            Haptics.tick(this)
            if (action.contains(e.x, e.y)) {
                if (LiveActivities.timerActive) LiveActivities.stopTimer() else { LiveActivities.startTimer(context, presets[selected]); onStarted?.invoke() }
            } else chips.indexOfFirst { it.contains(e.x, e.y) }.takeIf { it >= 0 && !LiveActivities.timerActive }?.let { selected = it }
            invalidate()
        }
        return true
    }
}

/**
 * Large Now Playing card = the Control Center media page. Proportions measured on the 562 x 1000px reference panel:
 * a big square artwork, title + more, a scrubber with times, transport, a volume slider and an AirPlay pill.
 */
class NowPlayingPanelView(context: Context) : LiquidGlassView(context) {
    var title: String? = null
    var artist: String? = null
    var art: Bitmap? = null
    var playing = false
    /** Output volume 0..1 (shown on the slider; dragging it calls [onVolume]). */
    var volume = 0.13f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onPrev: (() -> Unit)? = null
    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onVolume: ((Float) -> Unit)? = null
    var onAirPlay: (() -> Unit)? = null
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val m = Matrix()
    private val bar = RectF(); private val prev = RectF(); private val play = RectF(); private val next = RectF()
    private val vol = RectF(); private val air = RectF()
    private var volDrag = false
    private val tick = object : Runnable { override fun run() { invalidate(); postDelayed(this, 500) } }

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.11f; super.onSizeChanged(w, h, oldw, oldh) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    fun update(t: String?, a: String?, b: Bitmap?, isPlaying: Boolean) { title = t; artist = a; art = b; playing = isPlaying; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat(); val pad = w * 0.0854f
        val hasMedia = title != null
        val s = w - pad * 2
        rect.set(pad, h * 0.048f, pad + s, h * 0.048f + s)
        val b = art
        if (b != null && !b.isRecycled) {
            val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val sc = max(s / b.width, s / b.height)
            m.setScale(sc, sc); m.postTranslate(rect.left + (s - b.width * sc) / 2, rect.top + (s - b.height * sc) / 2); sh.setLocalMatrix(m)
            p.shader = sh; canvas.drawRoundRect(rect, s * 0.082f, s * 0.082f, p); p.shader = null
        } else {
            p.color = 0x26FFFFFF; canvas.drawRoundRect(rect, s * 0.082f, s * 0.082f, p)
        }
        val maxW = w - pad * 2 - w * 0.12f
        tp.textAlign = Paint.Align.LEFT
        tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = w * 0.055f
        val ty = h * 0.597f
        canvas.drawText(TextUtils.ellipsize(title ?: "Not Playing", tp, maxW, TextUtils.TruncateAt.END).toString(), pad, ty, tp)
        if (hasMedia && !artist.isNullOrEmpty()) {
            tp.color = 0x99FFFFFF.toInt(); tp.typeface = Fonts.regular; tp.textSize = w * 0.046f
            canvas.drawText(TextUtils.ellipsize(artist ?: "", tp, maxW, TextUtils.TruncateAt.END).toString(), pad, ty + w * 0.07f, tp)
        }
        Glyphs.draw(canvas, Glyphs.G.ELLIPSIS, w - pad - w * 0.05f, ty - w * 0.02f, w * 0.07f, 0x8CFFFFFF.toInt())
        // scrubber: 13px track, times underneath
        val L = LauncherNotificationService
        val by = h * 0.663f; val bt = w * 0.023f
        bar.set(pad, by - h * 0.03f, w - pad, by + h * 0.03f)
        p.color = 0x66FFFFFF; canvas.drawRoundRect(pad, by - bt / 2, w - pad, by + bt / 2, bt / 2, bt / 2, p)
        val dur = L.mediaDuration
        tp.textSize = w * 0.036f; tp.color = 0x70FFFFFF; tp.typeface = Fonts.regular
        if (dur > 0L && hasMedia) {
            val f = (L.mediaPosition.toFloat() / dur).coerceIn(0f, 1f)
            p.color = 0xFFFFFFFF.toInt(); canvas.drawRoundRect(pad, by - bt / 2, pad + (w - pad * 2) * f, by + bt / 2, bt / 2, bt / 2, p)
            tp.textAlign = Paint.Align.LEFT
            canvas.drawText(LiveActivities.format(L.mediaPosition), pad, h * 0.705f, tp)
            tp.textAlign = Paint.Align.RIGHT
            canvas.drawText("-" + LiveActivities.format((dur - L.mediaPosition).coerceAtLeast(0L)), w - pad, h * 0.705f, tp)
        } else {
            tp.textAlign = Paint.Align.LEFT; canvas.drawText("-:--", pad, h * 0.705f, tp)
            tp.textAlign = Paint.Align.RIGHT; canvas.drawText("--:--", w - pad, h * 0.705f, tp)
        }
        // transport
        val cy = h * 0.758f; val gs = w * 0.125f
        val dim = if (hasMedia) 0xFFFFFFFF.toInt() else 0x70FFFFFF
        Glyphs.draw(canvas, Glyphs.G.PREV, w * 0.283f, cy, gs, dim)
        Glyphs.draw(canvas, if (playing) Glyphs.G.PAUSE else Glyphs.G.PLAY, w * 0.505f, cy, gs * 1.25f, 0xFFFFFFFF.toInt())
        Glyphs.draw(canvas, Glyphs.G.NEXT, w * 0.715f, cy, gs, dim)
        val hr = w * 0.1f
        prev.set(w * 0.283f - hr, cy - hr, w * 0.283f + hr, cy + hr); play.set(w * 0.505f - hr, cy - hr, w * 0.505f + hr, cy + hr); next.set(w * 0.715f - hr, cy - hr, w * 0.715f + hr, cy + hr)
        // volume slider: speaker either side of a 13px track
        val vy = h * 0.854f; val vl = w * 0.174f; val vr = w * 0.795f
        vol.set(vl, vy - h * 0.03f, vr, vy + h * 0.03f)
        p.color = 0x66FFFFFF; canvas.drawRoundRect(vl, vy - bt / 2, vr, vy + bt / 2, bt / 2, bt / 2, p)
        p.color = 0xF2FFFFFF.toInt(); canvas.drawRoundRect(vl, vy - bt / 2, vl + (vr - vl) * volume, vy + bt / 2, bt / 2, bt / 2, p)
        Glyphs.draw(canvas, Glyphs.G.SPEAKER, w * 0.107f, vy, w * 0.06f, 0x80FFFFFF.toInt())
        Glyphs.draw(canvas, Glyphs.G.SPEAKER, w * 0.872f, vy, w * 0.075f, 0x80FFFFFF.toInt())
        // AirPlay pill
        val pw = w * 0.276f; val ph = w * 0.1014f; val pcy = h * 0.922f
        air.set(w * 0.498f - pw / 2, pcy - ph / 2, w * 0.498f + pw / 2, pcy + ph / 2)
        p.color = 0x33FFFFFF; canvas.drawRoundRect(air, ph / 2, ph / 2, p)
        Glyphs.draw(canvas, Glyphs.G.AIRPLAY, air.left + ph * 0.5f, pcy, ph * 0.5f, 0xFFFFFFFF.toInt())
        tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = w * 0.0445f; tp.textAlign = Paint.Align.LEFT
        canvas.drawText("AirPlay", air.left + ph * 0.95f, pcy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2, tp)
    }

    private fun volumeAt(x: Float) = ((x - vol.left) / vol.width()).coerceIn(0f, 1f)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val L = LauncherNotificationService
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (vol.contains(e.x, e.y)) { volDrag = true; volume = volumeAt(e.x); onVolume?.invoke(volume); parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> if (volDrag) { volume = volumeAt(e.x); onVolume?.invoke(volume) }
            MotionEvent.ACTION_CANCEL -> volDrag = false
            MotionEvent.ACTION_UP -> {
                if (volDrag) { volDrag = false; return true }
                when {
                    prev.contains(e.x, e.y) -> { Haptics.tick(this); onPrev?.invoke() }
                    play.contains(e.x, e.y) -> { Haptics.tick(this); onPlayPause?.invoke() }
                    next.contains(e.x, e.y) -> { Haptics.tick(this); onNext?.invoke() }
                    air.contains(e.x, e.y) -> { Haptics.tick(this); onAirPlay?.invoke() }
                    bar.contains(e.x, e.y) && L.mediaDuration > 0L -> { Haptics.tick(this); L.seekTo(((e.x - bar.left) / bar.width()).coerceIn(0f, 1f).times(L.mediaDuration).toLong()); invalidate() }
                }
            }
        }
        return true
    }
}

/**
 * One cell of the Connectivity page (reference: full-width 122px pills and 269px tiles): a 72px disc with the radio's
 * glyph, its name and its state ("Off", the Wi-Fi network...). [dimmed] greys it out when the radio is unavailable.
 */
class ConnCell(context: Context, val glyph: Glyphs.G, val title: String, val pill: Boolean, private val activeColor: Int = ConnectivityModule.BLUE) :
    LiquidGlassView(context) {
    var on = false
        set(v) { field = v; invalidate() }
    var sub = ""
        set(v) { field = v; invalidate() }
    /** Draw the little up/down chevrons after the state text (a menu in iOS). */
    var chevrons = false
        set(v) { field = v; invalidate() }
    var dimmed = false
        set(v) { field = v; invalidate() }
    var onTap: (() -> Unit)? = null
    var onLong: (() -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private var fired = false
    private val long = Runnable { fired = true; Haptics.heavy(this); onLong?.invoke() }

    init { glassStyle = STYLE_DARK; isClickable = true }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = if (pill) h / 2f else w * 0.186f; super.onSizeChanged(w, h, oldw, oldh) }

    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); highlight = if (pressed) 0.5f else 0f }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val k = width / (if (pill) 562f else 269f)
        val d = 72f * k
        val cx = 62f * k; val cy = (if (pill) 61f else 60f) * k
        p.color = if (on) activeColor else if (dimmed) 0x1FFFFFFF else 0x40FFFFFF
        canvas.drawCircle(cx, cy, d / 2, p)
        Glyphs.draw(canvas, glyph, cx, cy, d * 0.52f, if (dimmed && !on) 0x80FFFFFF.toInt() else 0xFFFFFFFF.toInt())
        val tx = (if (pill) 114f else 34f) * k
        val ty = (if (pill) 53f else 197f) * k
        val sy = (if (pill) 83f else 227f) * k
        tp.textAlign = Paint.Align.LEFT
        tp.typeface = Fonts.medium; tp.textSize = 25f * k; tp.color = if (dimmed) 0x73FFFFFF else 0xFFFFFFFF.toInt()
        canvas.drawText(title, tx, ty, tp)
        tp.typeface = Fonts.regular; tp.textSize = 24f * k; tp.color = if (dimmed) 0x66FFFFFF else 0xB3FFFFFF.toInt()
        val shown = TextUtils.ellipsize(sub, tp, width - tx - (if (chevrons) 40f * k else 12f * k), TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, tx, sy, tp)
        if (chevrons) {
            val chx = tx + tp.measureText(shown) + 11f * k; val cyy = sy - 8f * k
            Glyphs.draw(canvas, Glyphs.G.CHEVRON_UP, chx, cyy - 4f * k, 11f * k, tp.color)
            Glyphs.draw(canvas, Glyphs.G.CHEVRON_DOWN, chx, cyy + 4f * k, 11f * k, tp.color)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fired = false; isPressed = true; if (onLong != null) postDelayed(long, 450) }
            MotionEvent.ACTION_UP -> { removeCallbacks(long); isPressed = false; if (!fired) { Haptics.tick(this); onTap?.invoke() } }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(long); isPressed = false }
        }
        return true
    }
}

/**
 * The page switcher on the right edge of Control Center: heart (controls), music note (media), antenna (connectivity),
 * the current page white and the others dimmed. The view is 90 x 330 reference px; the icons sit at y = 56 / 168 / 277.
 */
class SideNavView(context: Context) : View(context) {
    var pos = 0f
        set(v) { field = v; invalidate() }
    var onSelect: ((Int) -> Unit)? = null
    private val glyphs = arrayOf(Glyphs.G.HEART, Glyphs.G.MUSIC_NOTE, Glyphs.G.ANTENNA)
    private val ys = floatArrayOf(56f, 168f, 277f)

    override fun onDraw(c: Canvas) {
        val k = width / 90f
        for (i in glyphs.indices) {
            val near = (1f - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)
            val a = (0x8C + (0xFF - 0x8C) * near).toInt()
            Glyphs.draw(c, glyphs[i], width / 2f, ys[i] * k, 36f * k, (a shl 24) or 0xFFFFFF)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val k = width / 90f
            val i = ys.indices.minByOrNull { kotlin.math.abs(e.y - ys[it] * k) } ?: return true
            if (kotlin.math.abs(e.y - ys[i] * k) < 55f * k) { Haptics.tick(this); onSelect?.invoke(i) }
        }
        return true
    }
}

/** "Add a Control" gallery: the controls that are currently off, each with a + button. */
class ControlGalleryView(context: Context, private val items: List<Triple<String, String, Glyphs.G>>) : LiquidGlassView(context) {
    var onPick: ((String) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.09f; super.onSizeChanged(w, h, oldw, oldh) }

    private fun rowH() = height / (items.size + 1f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val rh = rowH()
        tp.color = 0xB3FFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = rh * 0.3f; tp.textAlign = Paint.Align.CENTER
        canvas.drawText("Add a Control", w / 2, rh * 0.62f, tp)
        tp.textAlign = Paint.Align.LEFT
        for ((i, it) in items.withIndex()) {
            val cy = rh * (i + 1.5f); val r = rh * 0.3f; val cx = w * 0.07f + r
            p.color = 0x40FFFFFF; canvas.drawCircle(cx, cy, r, p)
            Glyphs.draw(canvas, it.third, cx, cy, r * 1.05f, 0xFFFFFFFF.toInt())
            tp.color = 0xFFFFFFFF.toInt(); tp.textSize = rh * 0.26f
            canvas.drawText(it.second, cx + r + w * 0.05f, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2, tp)
            p.color = 0xFF30D158.toInt(); canvas.drawCircle(w - w * 0.07f - r * 0.7f, cy, r * 0.7f, p)
            Glyphs.draw(canvas, Glyphs.G.PLUS, w - w * 0.07f - r * 0.7f, cy, r * 0.8f, 0xFFFFFFFF.toInt())
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val i = (e.y / rowH()).toInt() - 1
            items.getOrNull(i)?.let { Haptics.tick(this); onPick?.invoke(it.first) }
        }
        return true
    }
}

/** The "–" badge that appears on a control while Control Center is being edited. */
class RemoveBadgeView(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f
        p.color = 0xF2E5E5EA.toInt(); c.drawCircle(width / 2f, height / 2f, r, p)
        p.color = 0xFF1C1C1E.toInt()
        val hw = r * 0.5f; val hh = max(1.5f, r * 0.13f)
        c.drawRoundRect(width / 2f - hw, height / 2f - hh, width / 2f + hw, height / 2f + hh, hh, hh, p)
    }
}

/** Two small page dots for the Control Center pager. */
class PageDotsView(context: Context) : View(context) {
    var count = 2
    var pos = 0f
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val r = height / 2f; val gap = r * 3.2f
        val x0 = width / 2f - gap * (count - 1) / 2f
        for (i in 0 until count) {
            val near = (1f - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)
            p.color = 0xFFFFFFFF.toInt(); p.alpha = (90 + 165 * near).toInt()
            c.drawCircle(x0 + i * gap, height / 2f, r, p)
        }
    }
}
