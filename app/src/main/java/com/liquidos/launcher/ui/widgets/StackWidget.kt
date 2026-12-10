package com.liquidos.launcher.ui.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.ui.Springs
import com.liquidos.launcher.ui.invalidateGlass
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Smart Stack: several widgets stacked in one 2x2 slot. Swipe up / down to move through them (a spring settles on
 * the nearest one, with iOS-style resistance past the first and last); page dots sit on the right edge. Taps go to
 * the widget on top. Horizontal swipes still page the home screen.
 */
class StackWidget(context: Context) : FrameLayout(context) {
    private val widgets: List<BaseWidget> = listOf(WeatherWidget(context), CalendarWidget(context), BatteryWidget(context), ClockWidget(context))
    var actions: WidgetActions? = null
        set(v) { field = v; widgets.forEach { it.actions = v } }

    private var pos = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f; private var downY = 0f; private var startPos = 0f
    private var dragging = false
    private var vt: VelocityTracker? = null
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spring = SpringAnimation(this, object : FloatPropertyCompat<StackWidget>("stackPos") {
        override fun getValue(o: StackWidget) = o.pos
        override fun setValue(o: StackWidget, v: Float) { o.pos = v; o.layoutStack() }
    }).apply {
        setMinimumVisibleChange(0.002f)
        setSpring(SpringForce().setStiffness(Springs.PAGE_STIFFNESS).setDampingRatio(Springs.PAGE_DAMPING))
    }

    init {
        clipChildren = true
        widgets.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
        setWillNotDraw(false)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); layoutStack() }

    private fun layoutStack() {
        val h = height.toFloat()
        for ((i, w) in widgets.withIndex()) {
            val d = i - pos
            w.translationY = d * (h + 8f)
            w.visibility = if (abs(d) < 1.02f) VISIBLE else INVISIBLE
            val s = 1f - 0.06f * minOf(1f, abs(d))
            w.scaleX = s; w.scaleY = s
        }
        invalidateGlass(); invalidate()
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        val r = width * 0.011f; val gap = r * 3.4f
        val x = width - r * 3f
        val y0 = height / 2f - gap * (widgets.size - 1) / 2f
        for (i in widgets.indices) {
            dot.color = 0xFFFFFFFF.toInt(); dot.alpha = (90 + 165 * (1f - minOf(1f, abs(pos - i)))).toInt()
            c.drawCircle(x, y0 + i * gap, r, dot)
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; startPos = pos; dragging = false; spring.cancel(); vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e) }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (!dragging && abs(e.y - downY) > slop && abs(e.y - downY) > abs(e.x - downX) * 1.3f) {
                    dragging = true; parent?.requestDisallowInterceptTouchEvent(true); return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val raw = startPos + (downY - e.y) / maxOf(1, height)
                val last = (widgets.size - 1).toFloat()
                pos = when { raw < 0f -> -Springs.rubber(-raw * height, height.toFloat()) / height
                    raw > last -> last + Springs.rubber((raw - last) * height, height.toFloat()) / height
                    else -> raw }
                layoutStack()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                vt?.computeCurrentVelocity(1000)
                val v = -(vt?.yVelocity ?: 0f) / maxOf(1, height)       // pages per second
                val target = (pos + v * 0.18f).roundToInt().coerceIn(0, widgets.size - 1)
                spring.setStartVelocity(v)
                spring.animateToFinalPosition(target.toFloat())
            }
        }
        return dragging || e.actionMasked == MotionEvent.ACTION_DOWN
    }
}
