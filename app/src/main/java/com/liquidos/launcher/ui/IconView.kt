package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.liquidos.launcher.core.AppItem
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.FolderItem
import com.liquidos.launcher.core.HomeItem
import com.liquidos.launcher.core.IosIconPackManager
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.hypot

/**
 * One home-screen icon (app or folder): squircle bitmap + 8sp label + jiggle-mode "–" badge +
 * notification badge. Fully custom-drawn — no nested views, no per-frame allocation.
 */
class IconView(context: Context) : View(context) {

    interface Callback {
        fun onIconClick(v: IconView)
        fun onIconLongPress(v: IconView, rawX: Float, rawY: Float)
        fun onIconRemove(v: IconView)
        fun onIconDragStart(v: IconView, rawX: Float, rawY: Float): Boolean
        fun onIconDragMove(rawX: Float, rawY: Float)
        fun onIconDragEnd(rawX: Float, rawY: Float, cancelled: Boolean)
        fun isJiggling(): Boolean
    }

    var item: HomeItem? = null
        set(v) { field = v; label = resolveLabel(); isClock = (v as? AppItem)?.let { AppRepository.get(it.key) }?.let { IosIconPackManager.isClock(context, it.component) } == true; invalidate() }
    var callback: Callback? = null
    var iconSize = 96
    var labelSizePx = 24f
        set(v) { field = v; labelPaint.textSize = v; labelPaint.letterSpacing = Typo.tracking(v / resources.displayMetrics.scaledDensity) }
    /** Distance from the icon's bottom edge to the label baseline (reference: 32px of 750). */
    var labelBaselinePx = 0f
    /** Space above the icon for the badge overhang (the grid is shifted up by the same amount). */
    var topInsetPx = 0f
    var showLabel = true
    var badgeCount = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    var mergeHighlight = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var jiggle = false
        set(v) { if (field != v) { field = v; if (!v) rotation = 0f; invalidate() } }

    private var label = ""
    private var isClock = false
    private val tick = Runnable { invalidate() }

    private fun scheduleTick() {
        removeCallbacks(tick)
        if (isAttachedToWindow) postDelayed(tick, 1000 - System.currentTimeMillis() % 1000)
    }

    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.medium
        setShadowLayer(dp(1.5f), 0f, dp(0.5f), 0x66000000)
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val rect = RectF()
    private val glass = GlassPainter(this)
    private val folderPath = Path()
    private var folderPathSize = -1

    private var downX = 0f; private var downY = 0f
    private var pressed = false
    /** 0 at rest, 1 fully pressed; a bouncy spring so the icon squashes in and rebounds like iOS. */
    private var press = 0f
    private val pressProp = object : FloatPropertyCompat<IconView>("press") {
        override fun getValue(o: IconView) = o.press
        override fun setValue(o: IconView, v: Float) { o.press = v; o.invalidate() }
    }
    private val pressSpring = SpringAnimation(this, pressProp).apply { setMinimumVisibleChange(0.002f) }
    private fun animatePress(target: Float) {
        pressSpring.setSpring(SpringForce(target).setStiffness(Springs.PRESS_STIFFNESS).setDampingRatio(if (target > 0f) 0.9f else Springs.PRESS_DAMPING))
        pressSpring.start()
    }
    private var dragging = false
    private var longPressed = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = Runnable {
        if (pressed && !dragging) {
            longPressed = true
            Haptics.heavy(this)
            callback?.onIconLongPress(this, lastRawX, lastRawY)
        }
    }
    private var lastRawX = 0f; private var lastRawY = 0f

    fun resolveLabel(): String = when (val i = item) {
        is AppItem -> AppRepository.get(i.key)?.label ?: ""
        is FolderItem -> i.name
        else -> ""
    }

    fun refresh() { label = resolveLabel(); invalidate() }

    /** Top-left of the icon square inside this view. */
    fun iconLeft() = (width - iconSize) / 2f
    fun iconTop() = if (showLabel) topInsetPx else (height - iconSize) / 2f

    override fun onDraw(c: Canvas) {
        val l = iconLeft(); val t = iconTop()
        if (mergeHighlight) {
            val grow = iconSize * 0.14f
            val s = (iconSize + grow * 2) / iconSize.toFloat()
            c.save(); c.translate(l - grow, t - grow); c.scale(s, s)
            p.color = 0x59FFFFFF; c.drawPath(IosIconPackManager.squircle(iconSize.toFloat()), p)
            c.restore()
        }
        c.save()
        c.translate(l, t)
        val ps = if (jiggle) 1f else 1f - 0.08f * press
        c.scale(ps, ps, iconSize / 2f, iconSize / 2f)
        drawIconContent(c)
        if (pressed && !jiggle && !dragging) { p.color = 0x55000000; c.drawPath(IosIconPackManager.squircle(iconSize.toFloat()), p) }
        c.restore()

        if (showLabel && label.isNotEmpty()) {
            val txt = TextUtils.ellipsize(label, labelPaint, width - dp(2f), TextUtils.TruncateAt.END).toString()
            c.drawText(txt, width / 2f, t + iconSize + (if (labelBaselinePx > 0f) labelBaselinePx else labelSizePx * 1.4f), labelPaint)
        }
        if (badgeCount > 0 && !jiggle) {
            // iOS badge: 50px circle on the 750px reference (r = 0.208 x icon), its right edge 22px past the icon's, centre 7px below its top
            val r = iconSize * 0.208f
            val text = if (badgeCount > 9999) "9999+" else java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(badgeCount)
            p.color = 0xFFFF3B30.toInt()
            p.textSize = r * 1.1f; p.typeface = Fonts.regular; p.textAlign = Paint.Align.CENTER; p.letterSpacing = 0f
            val tw = maxOf(r * 2, p.measureText(text) + r * 0.8f)
            val right = l + iconSize + iconSize * 0.183f; val cy = t + iconSize * 0.058f
            rect.set(right - tw, cy - r, right, cy + r)
            c.drawRoundRect(rect, r, r, p)
            p.color = 0xFFFFFFFF.toInt()
            val fm = p.fontMetrics
            c.drawText(text, rect.centerX(), cy - (fm.ascent + fm.descent) / 2, p)
        }
        if (jiggle) drawRemoveBadge(c, l, t)
    }

    private fun drawIconContent(c: Canvas) {
        when (val i = item) {
            is AppItem -> {
                AppRepository.get(i.key)?.icon?.let { drawBitmap(c, it, 0f, 0f, iconSize.toFloat()) }
                if (isClock) {
                    IosIconPackManager.drawClockHands(c, iconSize)
                    scheduleTick()
                }
            }
            is FolderItem -> if (drawFolder(c, i)) scheduleTick()
            else -> {}
        }
    }

    private fun drawBitmap(c: Canvas, b: Bitmap, x: Float, y: Float, size: Float) {
        m.setScale(size / b.width, size / b.height); m.postTranslate(x, y)
        c.drawBitmap(b, m, iconPaint)
    }

    /** iOS folder: a glass squircle with a 3x3 (or 2x2) mini-grid of the first apps. */
    /** Returns true if a Clock icon is visible in the mini-grid (so the view keeps ticking). */
    private fun drawFolder(c: Canvas, f: FolderItem): Boolean {
        var hasClock = false
        if (folderPathSize != iconSize) { folderPath.set(IosIconPackManager.squircle(iconSize.toFloat())); folderPathSize = iconSize }
        glass.draw(c, folderPath, iconSize.toFloat(), offsetX = iconLeft(), offsetY = iconTop())
        val n = if (f.apps.size > 4) 3 else 2
        val pad = iconSize * (if (n == 3) 0.12f else 0.16f)
        val gap = iconSize * (if (n == 3) 0.05f else 0.08f)
        val cell = (iconSize - pad * 2 - gap * (n - 1)) / n
        for ((idx, key) in f.apps.take(n * n).withIndex()) {
            val a = AppRepository.get(key) ?: continue
            val cx = pad + (idx % n) * (cell + gap)
            val cy = pad + (idx / n) * (cell + gap)
            drawBitmap(c, a.icon, cx, cy, cell)
            if (IosIconPackManager.isClock(context, a.component)) {
                hasClock = true
                // Hands for the current time on the mini dial; redrawn every second.
                c.save(); c.translate(cx, cy); c.scale(cell / iconSize, cell / iconSize)
                IosIconPackManager.drawClockHands(c, iconSize)
                c.restore()
            }
        }
        return hasClock
    }

    private fun drawRemoveBadge(c: Canvas, l: Float, t: Float) {
        val r = iconSize * 0.14f
        val cx = l + r * 0.35f; val cy = t + r * 0.35f
        p.color = 0xF2E5E5EA.toInt(); c.drawCircle(cx, cy, r, p)
        p.color = 0xFF1C1C1E.toInt()
        val hw = r * 0.5f; val hh = maxOf(1.5f, r * 0.13f)
        c.drawRoundRect(cx - hw, cy - hh, cx + hw, cy + hh, hh, hh, p)
    }

    /** Snapshot of just the icon (for the drag shadow). */
    fun renderIconBitmap(): Bitmap {
        val b = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val wasJ = jiggle; jiggle = false
        drawIconContent(c)
        jiggle = wasJ
        return b
    }

    private fun hitRemoveBadge(x: Float, y: Float): Boolean {
        val r = iconSize * 0.14f
        return hypot(x - (iconLeft() + r * 0.35f), y - (iconTop() + r * 0.35f)) < r * 1.9f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        lastRawX = e.rawX; lastRawY = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; pressed = true; dragging = false; longPressed = false
                if (jiggle && hitRemoveBadge(e.x, e.y)) { pressed = false; Haptics.tick(this); callback?.onIconRemove(this); return false }
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                animatePress(1f)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) { callback?.onIconDragMove(e.rawX, e.rawY); return true }
                val moved = abs(e.x - downX) > slop || abs(e.y - downY) > slop
                if (moved) {
                    removeCallbacks(longPress)
                    val cb = callback
                    if ((longPressed || (cb?.isJiggling() == true)) && cb != null && cb.onIconDragStart(this, e.rawX, e.rawY)) {
                        dragging = true; pressed = false; animatePress(0f)
                        parent?.requestDisallowInterceptTouchEvent(true)
                        invalidate()
                        return true
                    }
                    if (!longPressed) { pressed = false; animatePress(0f); invalidate() }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                val cancelled = e.actionMasked == MotionEvent.ACTION_CANCEL
                if (dragging) {
                    dragging = false
                    callback?.onIconDragEnd(e.rawX, e.rawY, cancelled)
                } else if (pressed && !longPressed && !cancelled) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    callback?.onIconClick(this)
                }
                pressed = false
                animatePress(0f)
                invalidate()
            }
        }
        return true
    }
}
