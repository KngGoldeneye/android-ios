package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.liquidos.launcher.core.AppInfo

/** Small icon + label tile used in Spotlight suggestions, App Library and folder grids. */
class AppTileView(context: Context) : View(context) {
    var app: AppInfo? = null
        set(v) { field = v; invalidate() }
    var iconFraction = 0.62f
    var showLabel = true
    var jiggle = false
        set(v) { field = v; if (!v) rotation = 0f; invalidate() }
    var onRemoveTap: (() -> Unit)? = null
    /** Unread notifications for this app (see [com.liquidos.launcher.core.LauncherNotificationService.badgeCount]). */
    var badgeCount = 0
        set(v) { if (field != v) { val appeared = field == 0 && v > 0; field = v; if (appeared) badgePop.start(); invalidate() } }
    private val badgePop = Badges.Pop(this)
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.medium
        setShadowLayer(dp(1f), 0f, dp(0.5f), 0x55000000)
    }
    private val m = Matrix()

    init { isClickable = true }

    private fun iconSize() = (minOf(width.toFloat(), height * (if (showLabel) 0.78f else 1f)) * iconFraction / 0.78f).coerceAtMost(width * 0.86f)

    override fun onDraw(c: Canvas) {
        val a = app ?: return
        val s = iconSize()
        val l = (width - s) / 2
        val t = if (showLabel) (height - s - tp.textSize * 1.5f) / 2 else (height - s) / 2
        m.setScale(s / a.icon.width, s / a.icon.height); m.postTranslate(l, t)
        if (isPressed) ip.alpha = 170 else ip.alpha = 255
        c.drawBitmap(a.icon, m, ip)
        if (showLabel) {
            tp.textSize = maxOf(dp(8.5f), s * 0.17f); Typo.apply(tp, tp.textSize, resources.displayMetrics.density)
            c.drawText(TextUtils.ellipsize(a.label, tp, width - dp(2f), TextUtils.TruncateAt.END).toString(), width / 2f, t + s + tp.textSize * 1.25f, tp)
        }
        if (!jiggle) Badges.draw(c, p, badgeCount, l, t, s, badgePop.value)
        if (jiggle) {
            val r = s * 0.14f
            p.color = 0xF2E5E5EA.toInt(); c.drawCircle(l + r * 0.35f, t + r * 0.35f, r, p)
            p.color = 0xFF1C1C1E.toInt()
            c.drawRoundRect(l + r * 0.35f - r * 0.5f, t + r * 0.35f - r * 0.13f, l + r * 0.35f + r * 0.5f, t + r * 0.35f + r * 0.13f, r * 0.13f, r * 0.13f, p)
        }
    }

    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (jiggle && event.actionMasked == android.view.MotionEvent.ACTION_UP) {
            val s = iconSize(); val l = (width - s) / 2
            val t = if (showLabel) (height - s - tp.textSize * 1.5f) / 2 else (height - s) / 2
            if (kotlin.math.hypot(event.x - l, event.y - t) < s * 0.4f) { onRemoveTap?.invoke(); return true }
        }
        return super.onTouchEvent(event)
    }
}
