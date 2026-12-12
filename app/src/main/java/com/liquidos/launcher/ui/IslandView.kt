package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.LiveActivities
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.SystemStateMonitor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Dynamic Island: a black pill that stays exactly where [Island.rect] puts it (over the camera hole).
 * With a live activity running (music playing, countdown timer) it morphs into
 *  - a compact state: the pill widens and shows one glyph on each side of the camera hole, and
 *  - an expanded state (tap it): it grows DOWNWARD with controls, so nothing is ever drawn over the hole.
 * Without any activity it only draws the pill and never takes touches.
 *
 * Camera-hole safety: content is laid out in two wings left and right of [holeHalf] (the real cutout's half width,
 * or the virtual pill when the phone has no camera hole) and in the expanded state only below the pill's bottom edge.
 */
class IslandView(context: Context) : View(context) {
    /** Return true while something covers the island (the locked Lock Screen draws its own Face ID pill). */
    var suppressWhen: (() -> Boolean)? = null

    private val black = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val base = RectF()
    private val rect = RectF()
    private val tmp = RectF()
    private val m = Matrix()
    private val orange = 0xFFFF9F0A.toInt()

    private var compact = 0f
    private var expand = 0f
    private var compactTarget = 0f
    private var wantExpanded = false
    private var extraH = 0f

    private var musicActive = false
    private var timerActive = false
    private var ringing = false
    // minimal live activities: stopwatch, and a short "charging" flash when a charger is plugged in
    private var stopActive = false
    private var flashUntil = 0L
    private var wasCharging = SystemStateMonitor.charging
    private val sysListener = object : SystemStateMonitor.Listener {
        override fun onSystemStateChanged() {
            val ch = SystemStateMonitor.charging
            if (ch && !wasCharging && Prefs.liveActivities) flashUntil = SystemClock.elapsedRealtime() + 3000
            wasCharging = ch
            refresh()
        }
    }
    private var lastPlaying = 0L
    private var ticks = 0

    // hit areas of the expanded panel (view coordinates)
    private val prevHit = RectF(); private val playHit = RectF(); private val nextHit = RectF()
    private val barHit = RectF(); private val stopHit = RectF()
    private var downInside = false

    private fun spring(name: String, get: (IslandView) -> Float, set: (IslandView, Float) -> Unit) =
        SpringAnimation(this, object : FloatPropertyCompat<IslandView>(name) {
            override fun getValue(o: IslandView) = get(o)
            override fun setValue(o: IslandView, v: Float) { set(o, v); o.invalidate() }
        }).apply {
            setMinimumVisibleChange(0.002f)
            setSpring(SpringForce().setStiffness(Springs.MORPH_STIFFNESS).setDampingRatio(Springs.MORPH_DAMPING))
        }
    private val compactSpring = spring("compact", { it.compact }, { o, v -> o.compact = v })
    private val expandSpring = spring("expand", { it.expand }, { o, v -> o.expand = v })

    private val listener: () -> Unit = { refresh() }
    private val tick = object : Runnable {
        override fun run() {
            if (windowVisibility != View.VISIBLE) return      // no wakeups while another app or the screen-off is in front; coming back restarts it
            if (!musicActive && !timerActive && !stopActive && !flashing()) { refresh(); return }
            invalidate()
            if (++ticks % 12 == 0) refresh()
            postDelayed(this, 80)
        }
    }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == View.VISIBLE) refresh() else removeCallbacks(tick) }
    private val autoCollapse = Runnable { if (!ringing) setExpanded(false) }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        LauncherNotificationService.add(listener); LiveActivities.add(listener); SystemStateMonitor.add(sysListener)
        refresh()
    }

    override fun onDetachedFromWindow() {
        LauncherNotificationService.remove(listener); LiveActivities.remove(listener); SystemStateMonitor.remove(sysListener)
        removeCallbacks(tick); removeCallbacks(autoCollapse)
        compactSpring.cancel(); expandSpring.cancel()
        super.onDetachedFromWindow()
    }

    /** Re-reads what is playing / counting down and animates to the matching state. */
    fun refresh() {
        val L = LauncherNotificationService
        val now = SystemClock.elapsedRealtime()
        if (L.isPlaying) lastPlaying = now
        val rawMusic = Prefs.liveActivities && L.mediaTitle != null && (L.isPlaying || (lastPlaying != 0L && now - lastPlaying < 15_000))
        val rawTimer = Prefs.liveActivities && LiveActivities.timerActive
        val hidden = suppressWhen?.invoke() == true
        musicActive = rawMusic && !hidden
        timerActive = rawTimer && !hidden
        ringing = timerActive && LiveActivities.timerRinging
        val rawStop = Prefs.liveActivities && com.liquidos.launcher.core.Stopwatch.running
        stopActive = rawStop && !hidden && !musicActive && !timerActive
        val flash = flashing() && !hidden && !musicActive && !timerActive && !stopActive
        val show = musicActive || timerActive || stopActive || flash
        val target = if (show) 1f else 0f
        if (target != compactTarget) { compactTarget = target; compactSpring.animateToFinalPosition(target) }
        if (ringing && !wantExpanded) setExpanded(true)
        if (!show && wantExpanded) setExpanded(false)
        if (wantExpanded) { val e = expandedExtra(); if (e != extraH) { extraH = e; requestLayout() } }
        // keep ticking while something is live, even if hidden by the lock screen, so it comes back by itself
        if (rawMusic || rawTimer || rawStop || flash) { removeCallbacks(tick); postDelayed(tick, 80) } else removeCallbacks(tick)
        invalidate()
    }

    private fun flashing() = SystemClock.elapsedRealtime() < flashUntil

    private fun setExpanded(on: Boolean) {
        wantExpanded = on
        removeCallbacks(autoCollapse)
        if (on) {
            extraH = expandedExtra(); requestLayout()
            expandSpring.animateToFinalPosition(1f)
            if (!ringing) postDelayed(autoCollapse, 7000)
        } else {
            expandSpring.animateToFinalPosition(0f)
            postDelayed({ if (!wantExpanded) requestLayout() }, 450)
        }
    }

    // ------------------------------------------------------------------ geometry
    private fun musicH(w: Float) = w * 0.30f
    private fun timerH(w: Float) = w * 0.15f

    private fun expandedExtra(): Float {
        val w = width.toFloat()
        if (w <= 0f) return 0f
        val gap = w * 0.03f
        var h = gap * 1.2f
        if (musicActive) h += musicH(w)
        if (timerActive) h += timerH(w)
        if (musicActive && timerActive) h += gap
        return h + gap * 1.4f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        var h = MeasureSpec.getSize(heightMeasureSpec)
        if (wantExpanded || expand > 0.01f) {
            Island.rect(w.toFloat(), tmp)
            h = max(h, (tmp.top + tmp.height() + max(extraH, expandedExtra())).toInt() + 2)
        }
        setMeasuredDimension(w, h)
    }

    /** Half width of the area the content must stay out of: the real camera hole, or the virtual pill. */
    private fun holeHalf(w: Float): Float {
        val c = Island.cutout
        return if (c != null && c.width() > 0f) min(c.width() / 2f, w * 0.06f) + w * 0.012f else base.width() / 2f
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        Island.rect(w, base)
        val bh = base.height(); val cx = base.centerX()
        val cmp = compact.coerceAtLeast(0f); val exp = expand.coerceAtLeast(0f)
        val hole = holeHalf(w)
        val wing = w * 0.115f
        val compW = max(base.width(), 2f * (hole + wing))
        var rw = base.width() + (compW - base.width()) * min(cmp, 1.1f)
        val expW = min(w * 0.94f, w * 0.9f)
        rw += (max(expW, rw) - rw) * min(exp, 1.1f)
        val rh = bh + extraH * min(exp, 1.1f)
        rect.set(cx - rw / 2f, base.top, cx + rw / 2f, base.top + rh)
        val r = min(rh / 2f, w * 0.06f + bh * 0.2f * (1f - min(exp, 1f)))
        c.drawRoundRect(rect, r, r, black)
        if (cmp < 0.02f) return
        if (exp < 0.98f && cmp > 0.55f) {
            val a = (((cmp - 0.55f) / 0.45f).coerceIn(0f, 1f) * (1f - exp * 1.8f).coerceIn(0f, 1f) * 255).toInt()
            if (a > 0) { c.saveLayerAlpha(rect.left, rect.top, rect.right, rect.bottom, a); drawCompact(c, hole, bh, cx); c.restore() }
        }
        if (exp > 0.4f) {
            val a = (((exp - 0.4f) / 0.6f).coerceIn(0f, 1f) * 255).toInt()
            c.saveLayerAlpha(rect.left, rect.top, rect.right, rect.bottom, a); drawExpanded(c, w); c.restore()
        }
    }

    // ------------------------------------------------------------------ compact
    private fun drawCompact(c: Canvas, hole: Float, bh: Float, cx: Float) {
        val gap = width * 0.008f
        val pad = bh * 0.3f
        val s = bh * 0.64f
        val cy = base.centerY()
        val leftX = rect.left + pad
        val rightEdge = rect.right - pad
        val leftLimit = cx - hole - gap
        val rightStart = cx + hole + gap
        // left wing: album art, or the timer glyph when only a timer runs
        if (musicActive) drawArt(c, leftX, cy - s / 2f, min(s, leftLimit - leftX))
        else if (timerActive) Glyphs.draw(c, Glyphs.G.TIMER, leftX + s / 2f, cy, s, orange)
        if (!musicActive && !timerActive) {
            if (stopActive) {
                val green = 0xFF30D158.toInt()
                Glyphs.draw(c, Glyphs.G.STOPWATCH, leftX + s / 2f, cy, s, green)
                tp.typeface = Fonts.medium; tp.color = green; tp.textAlign = Paint.Align.RIGHT; tp.alpha = 255
                tp.textSize = bh * 0.44f
                val txt = com.liquidos.launcher.core.Stopwatch.format(com.liquidos.launcher.core.Stopwatch.elapsed())
                val avail = rightEdge - rightStart; val tw = tp.measureText(txt)
                if (tw > avail) tp.textSize *= avail / tw
                c.drawText(txt, rightEdge, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2f, tp)
            } else {
                val green = 0xFF30D158.toInt()
                Glyphs.draw(c, Glyphs.G.BOLT, leftX + s / 2f, cy, s, green)
                tp.typeface = Fonts.medium; tp.color = green; tp.textAlign = Paint.Align.RIGHT; tp.alpha = 255
                tp.textSize = bh * 0.44f
                c.drawText("${SystemStateMonitor.batteryLevel}%", rightEdge, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2f, tp)
            }
            return
        }
        // right wing: remaining time, or the equaliser
        if (timerActive) {
            val txt = if (ringing) "00:00" else LiveActivities.format(LiveActivities.timerRemaining())
            tp.typeface = Fonts.medium; tp.color = orange; tp.textAlign = Paint.Align.RIGHT
            tp.textSize = bh * 0.44f
            val avail = rightEdge - rightStart
            val tw = tp.measureText(txt)
            if (tw > avail) tp.textSize *= avail / tw
            val alphaPulse = if (ringing && (SystemClock.uptimeMillis() / 400) % 2 == 0L) 90 else 255
            tp.alpha = alphaPulse
            c.drawText(txt, rightEdge, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2f, tp)
        } else if (musicActive) {
            drawEqualizer(c, rightEdge - s * 0.85f, cy, s)
        }
    }

    private fun drawEqualizer(c: Canvas, x: Float, cy: Float, s: Float) {
        val bw = s * 0.15f; val gap = s * 0.1f
        val t = SystemClock.uptimeMillis() / 1000f
        val playing = LauncherNotificationService.isPlaying
        p.shader = null; p.color = 0xFF30D158.toInt()
        for (i in 0 until 4) {
            val f = if (playing) 0.3f + 0.7f * abs(sin(t * (3.1f + i * 1.3f) + i * 1.7f)) else 0.25f
            val bh = s * f
            val bx = x + i * (bw + gap)
            c.drawRoundRect(bx, cy - bh / 2f, bx + bw, cy + bh / 2f, bw / 2f, bw / 2f, p)
        }
    }

    private fun drawArt(c: Canvas, x: Float, y: Float, s: Float, radiusFrac: Float = 0.22f) {
        if (s <= 0f) return
        tmp.set(x, y, x + s, y + s)
        val b = LauncherNotificationService.mediaArt
        if (b != null && !b.isRecycled) {
            val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val sc = max(s / b.width, s / b.height)
            m.setScale(sc, sc); m.postTranslate(x + (s - b.width * sc) / 2f, y + (s - b.height * sc) / 2f); sh.setLocalMatrix(m)
            p.shader = sh; c.drawRoundRect(tmp, s * radiusFrac, s * radiusFrac, p); p.shader = null
        } else {
            p.shader = null; p.color = 0xFF2C2C2E.toInt(); c.drawRoundRect(tmp, s * radiusFrac, s * radiusFrac, p)
            Glyphs.draw(c, Glyphs.G.SPEAKER, tmp.centerX(), tmp.centerY(), s * 0.5f, 0xB3FFFFFF.toInt())
        }
    }

    // ------------------------------------------------------------------ expanded
    private fun drawExpanded(c: Canvas, w: Float) {
        prevHit.setEmpty(); playHit.setEmpty(); nextHit.setEmpty(); barHit.setEmpty(); stopHit.setEmpty()
        val gap = w * 0.03f
        val x0 = rect.left + w * 0.05f
        val cw = rect.width() - w * 0.1f
        var y = base.bottom + gap * 1.2f          // always below the camera hole
        if (musicActive) { drawMusic(c, x0, y, cw, musicH(w)); y += musicH(w) + gap }
        if (timerActive) drawTimer(c, x0, y, cw, timerH(w))
    }

    private fun drawMusic(c: Canvas, x: Float, y: Float, cw: Float, h: Float) {
        val L = LauncherNotificationService
        val art = h * 0.42f
        drawArt(c, x, y, art, 0.2f)
        val tx = x + art + h * 0.08f
        val maxW = cw - art - h * 0.08f
        tp.textAlign = Paint.Align.LEFT; tp.alpha = 255
        tp.typeface = Fonts.medium; tp.color = Color.WHITE; tp.textSize = h * 0.12f
        c.drawText(TextUtils.ellipsize(L.mediaTitle ?: "", tp, maxW, TextUtils.TruncateAt.END).toString(), tx, y + art * 0.44f, tp)
        tp.typeface = Fonts.regular; tp.color = 0x99FFFFFF.toInt(); tp.textSize = h * 0.105f
        c.drawText(TextUtils.ellipsize(L.mediaArtist ?: "", tp, maxW, TextUtils.TruncateAt.END).toString(), tx, y + art * 0.86f, tp)
        // progress
        val dur = L.mediaDuration
        val by = y + h * 0.56f; val bt = max(3f, h * 0.035f)
        barHit.set(x, by - h * 0.07f, x + cw, by + h * 0.07f)
        p.shader = null; p.color = 0x40FFFFFF; c.drawRoundRect(x, by - bt / 2f, x + cw, by + bt / 2f, bt / 2f, bt / 2f, p)
        if (dur > 0L) {
            val f = (L.mediaPosition.toFloat() / dur).coerceIn(0f, 1f)
            p.color = Color.WHITE; c.drawRoundRect(x, by - bt / 2f, x + cw * f, by + bt / 2f, bt / 2f, bt / 2f, p)
            tp.textSize = h * 0.085f; tp.color = 0x99FFFFFF.toInt()
            tp.textAlign = Paint.Align.LEFT; c.drawText(LiveActivities.format(L.mediaPosition), x, by + h * 0.17f, tp)
            tp.textAlign = Paint.Align.RIGHT; c.drawText("-" + LiveActivities.format((dur - L.mediaPosition).coerceAtLeast(0L)), x + cw, by + h * 0.17f, tp)
        }
        // transport controls
        val cy = y + h * 0.83f; val gs = h * 0.19f
        val mid = x + cw / 2f
        Glyphs.draw(c, Glyphs.G.PREV, mid - cw * 0.26f, cy, gs, Color.WHITE)
        Glyphs.draw(c, if (L.isPlaying) Glyphs.G.PAUSE else Glyphs.G.PLAY, mid, cy, gs * 1.2f, Color.WHITE)
        Glyphs.draw(c, Glyphs.G.NEXT, mid + cw * 0.26f, cy, gs, Color.WHITE)
        val hr = h * 0.17f
        prevHit.set(mid - cw * 0.26f - hr, cy - hr, mid - cw * 0.26f + hr, cy + hr)
        playHit.set(mid - hr, cy - hr, mid + hr, cy + hr)
        nextHit.set(mid + cw * 0.26f - hr, cy - hr, mid + cw * 0.26f + hr, cy + hr)
    }

    private fun drawTimer(c: Canvas, x: Float, y: Float, cw: Float, h: Float) {
        val cy = y + h / 2f
        val rr = h * 0.34f
        // ring: remaining fraction of the countdown
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = rr * 0.28f; p.strokeCap = Paint.Cap.ROUND
        tmp.set(x + rr * 0.2f, cy - rr, x + rr * 0.2f + rr * 2f, cy + rr)
        p.color = 0x33FF9F0A; c.drawOval(tmp, p)
        val frac = if (ringing) 1f else if (LiveActivities.timerTotal > 0L) LiveActivities.timerRemaining().toFloat() / LiveActivities.timerTotal else 0f
        p.color = orange; c.drawArc(tmp, -90f, 360f * frac.coerceIn(0f, 1f), false, p)
        p.style = Paint.Style.FILL
        Glyphs.draw(c, Glyphs.G.TIMER, tmp.centerX(), tmp.centerY(), rr * 0.9f, orange)
        // time
        tp.textAlign = Paint.Align.LEFT; tp.typeface = Fonts.light; tp.color = orange; tp.alpha = 255
        tp.textSize = h * 0.5f
        val txt = if (ringing) "Time's Up" else LiveActivities.format(LiveActivities.timerRemaining())
        c.drawText(txt, tmp.right + h * 0.2f, cy - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2f, tp)
        // stop
        val sr = h * 0.32f
        val sx = x + cw - sr
        p.color = 0xFFFF453A.toInt(); c.drawCircle(sx, cy, sr, p)
        Glyphs.draw(c, Glyphs.G.XMARK, sx, cy, sr * 1.05f, Color.WHITE)
        stopHit.set(sx - sr * 1.2f, cy - sr * 1.2f, sx + sr * 1.2f, cy + sr * 1.2f)
    }

    // ------------------------------------------------------------------ touch
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if ((!musicActive && !timerActive) || compact < 0.5f) return false     // idle pill never takes touches
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tmp.set(rect); tmp.inset(-dp(4f), -dp(4f))
                downInside = tmp.contains(e.x, e.y)
                return downInside
            }
            MotionEvent.ACTION_UP -> {
                if (!downInside) return false
                downInside = false
                tap(e.x, e.y)
                return true
            }
            MotionEvent.ACTION_CANCEL -> { downInside = false; return true }
        }
        return downInside
    }

    private fun tap(x: Float, y: Float) {
        Haptics.tick(this)
        if (expand < 0.5f) { setExpanded(true); return }
        val L = LauncherNotificationService
        when {
            prevHit.contains(x, y) -> L.previous(context)
            playHit.contains(x, y) -> L.playPause(context)
            nextHit.contains(x, y) -> L.next(context)
            stopHit.contains(x, y) -> LiveActivities.stopTimer()
            barHit.contains(x, y) && L.mediaDuration > 0L ->
                L.seekTo((((x - barHit.left) / barHit.width()).coerceIn(0f, 1f) * L.mediaDuration).toLong())
            y < base.bottom -> { setExpanded(false); return }
        }
        removeCallbacks(autoCollapse)
        if (!ringing) postDelayed(autoCollapse, 7000)
        postDelayed({ invalidate() }, 250)
    }
}
