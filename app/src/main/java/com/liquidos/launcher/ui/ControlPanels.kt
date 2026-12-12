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
    private val tick = object : Runnable { override fun run() { if (windowVisibility != VISIBLE) return; invalidate(); postDelayed(this, 250) } }

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.1f; super.onSizeChanged(w, h, oldw, oldh) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); LiveActivities.add(listener); post(tick) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); removeCallbacks(tick); if (visibility == VISIBLE) post(tick) }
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

/** Large Now Playing card: artwork, title, scrubbable progress and transport controls. */
class NowPlayingPanelView(context: Context) : LiquidGlassView(context) {
    var title: String? = null
    var artist: String? = null
    var art: Bitmap? = null
    var playing = false
    var onPrev: (() -> Unit)? = null
    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val m = Matrix()
    private val bar = RectF(); private val prev = RectF(); private val play = RectF(); private val next = RectF()
    private val tick = object : Runnable { override fun run() { if (windowVisibility != VISIBLE) return; invalidate(); postDelayed(this, 500) } }

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.1f; super.onSizeChanged(w, h, oldw, oldh) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); removeCallbacks(tick); if (visibility == VISIBLE) post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    fun update(t: String?, a: String?, b: Bitmap?, isPlaying: Boolean) { title = t; artist = a; art = b; playing = isPlaying; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat(); val pad = w * 0.08f
        val s = min(w - pad * 2, h * 0.5f)
        rect.set((w - s) / 2, pad, (w + s) / 2, pad + s)
        val b = art
        if (b != null && !b.isRecycled) {
            val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val sc = max(s / b.width, s / b.height)
            m.setScale(sc, sc); m.postTranslate(rect.left + (s - b.width * sc) / 2, rect.top + (s - b.height * sc) / 2); sh.setLocalMatrix(m)
            p.shader = sh; canvas.drawRoundRect(rect, s * 0.07f, s * 0.07f, p); p.shader = null
        } else {
            p.color = 0x33FFFFFF; canvas.drawRoundRect(rect, s * 0.07f, s * 0.07f, p)
            Glyphs.draw(canvas, Glyphs.G.SPEAKER, rect.centerX(), rect.centerY(), s * 0.3f, 0x99FFFFFF.toInt())
        }
        val maxW = w - pad * 2
        tp.textAlign = Paint.Align.LEFT
        tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = h * 0.055f
        canvas.drawText(TextUtils.ellipsize(title ?: "Not Playing", tp, maxW, TextUtils.TruncateAt.END).toString(), pad, rect.bottom + h * 0.075f, tp)
        tp.color = 0x99FFFFFF.toInt(); tp.typeface = Fonts.regular; tp.textSize = h * 0.046f
        canvas.drawText(TextUtils.ellipsize(artist ?: "", tp, maxW, TextUtils.TruncateAt.END).toString(), pad, rect.bottom + h * 0.135f, tp)
        // progress
        val L = LauncherNotificationService
        val by = h * 0.80f; val bt = max(4f, h * 0.012f)
        bar.set(pad, by - h * 0.03f, w - pad, by + h * 0.03f)
        p.color = 0x40FFFFFF; canvas.drawRoundRect(pad, by - bt / 2, w - pad, by + bt / 2, bt / 2, bt / 2, p)
        val dur = L.mediaDuration
        if (dur > 0L) {
            val f = (L.mediaPosition.toFloat() / dur).coerceIn(0f, 1f)
            p.color = 0xFFFFFFFF.toInt(); canvas.drawRoundRect(pad, by - bt / 2, pad + (w - pad * 2) * f, by + bt / 2, bt / 2, bt / 2, p)
            tp.textSize = h * 0.032f; tp.color = 0x99FFFFFF.toInt()
            canvas.drawText(LiveActivities.format(L.mediaPosition), pad, by + h * 0.055f, tp)
            tp.textAlign = Paint.Align.RIGHT
            canvas.drawText("-" + LiveActivities.format((dur - L.mediaPosition).coerceAtLeast(0L)), w - pad, by + h * 0.055f, tp)
        }
        val cy = h * 0.92f; val gs = h * 0.07f
        Glyphs.draw(canvas, Glyphs.G.PREV, w * 0.25f, cy, gs, 0xFFFFFFFF.toInt())
        Glyphs.draw(canvas, if (playing) Glyphs.G.PAUSE else Glyphs.G.PLAY, w * 0.5f, cy, gs * 1.2f, 0xFFFFFFFF.toInt())
        Glyphs.draw(canvas, Glyphs.G.NEXT, w * 0.75f, cy, gs, 0xFFFFFFFF.toInt())
        val hr = h * 0.06f
        prev.set(w * 0.25f - hr, cy - hr, w * 0.25f + hr, cy + hr); play.set(w * 0.5f - hr, cy - hr, w * 0.5f + hr, cy + hr); next.set(w * 0.75f - hr, cy - hr, w * 0.75f + hr, cy + hr)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val L = LauncherNotificationService
            when {
                prev.contains(e.x, e.y) -> { Haptics.tick(this); onPrev?.invoke() }
                play.contains(e.x, e.y) -> { Haptics.tick(this); onPlayPause?.invoke() }
                next.contains(e.x, e.y) -> { Haptics.tick(this); onNext?.invoke() }
                bar.contains(e.x, e.y) && L.mediaDuration > 0L -> { Haptics.tick(this); L.seekTo(((e.x - bar.left) / bar.width()).coerceIn(0f, 1f).times(L.mediaDuration).toLong()); invalidate() }
            }
        }
        return true
    }
}

/** "Add a Control" gallery: the controls that are currently off, each with a + button. */
class ControlGalleryView(context: Context, private val items: List<Item>) : LiquidGlassView(context) {
    /** A row of the gallery: a section header ([header] set), a built-in control (glyph) or an app (icon). */
    class Item(val id: String, val title: String, val glyph: Glyphs.G? = null, val icon: Bitmap? = null, val header: Boolean = false)

    var onPick: ((String) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var scroll = 0f
    private var downY = 0f; private var lastY = 0f; private var moved = false
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.09f; super.onSizeChanged(w, h, oldw, oldh) }

    private fun rowH() = width * 0.15f
    /** Height that shows the whole list, up to [max]. */
    fun desiredHeight(max: Int) = minOf(max, (rowH() * (items.size + 1.2f)).toInt())
    private fun contentH() = rowH() * (items.size + 1)
    private fun maxScroll() = (contentH() - height).coerceAtLeast(0f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val rh = rowH()
        canvas.save(); canvas.clipRect(0f, 0f, w, height.toFloat())
        tp.color = 0xB3FFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = rh * 0.3f; tp.textAlign = Paint.Align.CENTER
        canvas.drawText("Add a Control", w / 2, rh * 0.62f - scroll, tp)
        for ((i, it) in items.withIndex()) {
            val top = rh * (i + 1) - scroll
            if (top + rh < 0 || top > height) continue
            val cy = top + rh * 0.5f
            if (it.header) {
                tp.color = 0x99FFFFFF.toInt(); tp.typeface = Fonts.bold; tp.textSize = rh * 0.22f; tp.textAlign = Paint.Align.LEFT
                canvas.drawText(it.title.uppercase(), w * 0.07f, top + rh * 0.68f, tp); continue
            }
            val r = rh * 0.3f; val cx = w * 0.07f + r
            if (it.icon != null) canvas.drawBitmap(it.icon, null, android.graphics.RectF(cx - r, cy - r, cx + r, cy + r), ip)
            else { p.color = 0x40FFFFFF; canvas.drawCircle(cx, cy, r, p); it.glyph?.let { g -> Glyphs.draw(canvas, g, cx, cy, r * 1.05f, 0xFFFFFFFF.toInt()) } }
            tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = rh * 0.26f; tp.textAlign = Paint.Align.LEFT
            canvas.drawText(it.title, cx + r + w * 0.05f, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2, tp)
            p.color = 0xFF30D158.toInt(); canvas.drawCircle(w - w * 0.07f - r * 0.7f, cy, r * 0.7f, p)
            Glyphs.draw(canvas, Glyphs.G.PLUS, w - w * 0.07f - r * 0.7f, cy, r * 0.8f, 0xFFFFFFFF.toInt())
        }
        canvas.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; lastY = e.y; moved = false; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && Math.abs(e.y - downY) > slop) moved = true
                if (moved) { scroll = (scroll - (e.y - lastY)).coerceIn(0f, maxScroll()); invalidate() }
                lastY = e.y
            }
            MotionEvent.ACTION_UP -> if (!moved) {
                val i = ((e.y + scroll) / rowH()).toInt() - 1
                items.getOrNull(i)?.takeIf { !it.header }?.let { Haptics.tick(this); onPick?.invoke(it.id) }
            }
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

/**
 * Long-press detail panel for a Control Center tile: a title row plus tappable rows, each with a value or a check.
 * Rows re-read their text/state on every draw, so the panel stays live after a tap.
 */
class DetailPanelView(context: Context) : LiquidGlassView(context) {
    class Row(val label: String, val value: () -> String = { "" }, val checked: (() -> Boolean)? = null, val tap: () -> Unit)
    var title = ""
    var rows: List<Row> = emptyList()
    var onAction: (() -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var down = -1

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.09f; super.onSizeChanged(w, h, oldw, oldh) }
    private fun rowH() = height / (rows.size + 1.2f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val rh = rowH()
        tp.typeface = Fonts.bold; tp.color = 0xFFFFFFFF.toInt(); tp.textSize = rh * 0.3f; tp.textAlign = Paint.Align.LEFT
        canvas.drawText(title, w * 0.07f, rh * 0.7f, tp)
        rows.forEachIndexed { i, r ->
            val top = rh * (i + 1.2f)
            if (down == i) { p.color = 0x22FFFFFF; canvas.drawRect(0f, top, w, top + rh, p) }
            p.color = 0x22FFFFFF; canvas.drawRect(w * 0.07f, top, w * 0.93f, top + 1f, p)
            tp.typeface = Fonts.medium; tp.color = 0xFFFFFFFF.toInt(); tp.textSize = rh * 0.27f; tp.textAlign = Paint.Align.LEFT
            canvas.drawText(r.label, w * 0.07f, top + rh * 0.6f, tp)
            val chk = r.checked?.invoke()
            if (chk == true) Glyphs.draw(canvas, Glyphs.G.CHECK, w * 0.89f, top + rh / 2, rh * 0.4f, 0xFF0A84FF.toInt())
            else if (chk == null) {
                tp.typeface = Fonts.regular; tp.color = 0x99FFFFFF.toInt(); tp.textSize = rh * 0.23f; tp.textAlign = Paint.Align.RIGHT
                canvas.drawText(r.value(), w * 0.93f, top + rh * 0.6f, tp)
            }
        }
    }

    private fun hit(e: MotionEvent): Int { val i = ((e.y - rowH() * 1.2f) / rowH()).toInt(); return if (e.y >= rowH() * 1.2f && i in rows.indices) i else -1 }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = hit(e); invalidate() }
            MotionEvent.ACTION_UP -> { val d = down; down = -1; if (d >= 0 && hit(e) == d) { Haptics.tick(this); rows[d].tap(); onAction?.invoke() }; invalidate() }
            MotionEvent.ACTION_CANCEL -> { down = -1; invalidate() }
        }
        return true
    }
}
