package com.liquidos.launcher.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.ui.Haptics
import kotlin.math.hypot

/** Wraps a widget: adds the jiggle-mode "–" badge and routes long-press to jiggle mode. */
class WidgetHostView(context: Context, val item: WidgetItem, val content: View) : FrameLayout(context) {

    interface Callback {
        fun onWidgetLongPress(host: WidgetHostView)
        fun onWidgetRemove(host: WidgetHostView)
        fun onWidgetEdit(host: WidgetHostView)
        fun isJiggling(): Boolean
    }

    var callback: Callback? = null
    var jiggle = false
        set(v) { if (field != v) { field = v; if (!v) rotation = 0f; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var downX = 0f; private var downY = 0f

    init {
        clipChildren = false
        setWillNotDraw(false)
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        content.setOnLongClickListener { Haptics.heavy(this); callback?.onWidgetLongPress(this); true }
    }

    private fun badgeR() = minOf(width, height) * 0.08f

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        if (jiggle) {
            val r = badgeR()
            p.color = 0xF2E5E5EA.toInt(); c.drawCircle(r * 0.6f, r * 0.6f, r, p)
            p.color = 0xFF1C1C1E.toInt()
            val hw = r * 0.5f; val hh = maxOf(1.5f, r * 0.13f)
            c.drawRoundRect(r * 0.6f - hw, r * 0.6f - hh, r * 0.6f + hw, r * 0.6f + hh, hh, hh, p)
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (jiggle) return true // in jiggle mode the content is inert
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!jiggle) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.x; downY = e.y }
        if (e.actionMasked == MotionEvent.ACTION_UP && hypot(e.x - downX, e.y - downY) < android.view.ViewConfiguration.get(context).scaledTouchSlop) {
            if (hypot(e.x - badgeR() * 0.6f, e.y - badgeR() * 0.6f) < badgeR() * 2.2f) {
                Haptics.tick(this); callback?.onWidgetRemove(this)
            } else callback?.onWidgetEdit(this)   // tap a wobbling widget to edit it
        }
        return true
    }
}
