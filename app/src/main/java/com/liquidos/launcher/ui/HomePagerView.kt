package com.liquidos.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Horizontal home-screen pager. Pages are laid side by side and scrolled with an AndroidX
 * SpringAnimation (DAMPING_RATIO_NO_BOUNCY / STIFFNESS_MEDIUM) — the same feel as iOS paging.
 * Over-scrolling past the last page opens the App Library.
 */
class HomePagerView(context: Context) : ViewGroup(context) {

    interface Listener {
        fun onPageScrolled(position: Float)
        fun onPageSelected(page: Int)
        fun onOverscrollPastEnd()
        fun shouldBlockIntercept(x: Float, y: Float): Boolean
        fun onEmptyTap()
        fun onEmptyLongPress()
    }

    private val emptyLongPress = Runnable { if (!dragging) listener?.onEmptyLongPress() }

    var listener: Listener? = null
    var currentPage = 0; private set
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var velocity: VelocityTracker? = null
    private var downX = 0f; private var downY = 0f; private var lastX = 0f
    private var dragging = false
    private var blocked = false
    /** Finger position as if the pager had no edges; the shown scroll is this passed through [Springs.rubber]. */
    private var rawScroll = 0f

    private val scrollProp = object : FloatPropertyCompat<HomePagerView>("pagerScroll") {
        override fun getValue(o: HomePagerView) = o.scrollX.toFloat()
        override fun setValue(o: HomePagerView, v: Float) { o.scrollTo(v.roundToInt(), 0) }
    }
    private val spring = SpringAnimation(this, scrollProp).also {
        it.setSpring(Springs.force(Springs.Preset(Springs.PAGE_STIFFNESS, Springs.PAGE_DAMPING)))
    }

    val pageCount: Int get() = childCount

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        for (i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
        if (!spring.isRunning && !dragging) scrollTo(currentPage.coerceIn(0, maxOf(0, childCount - 1)) * w, 0)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (width > 0) {
            listener?.onPageScrolled(l / width.toFloat())
            // glass widgets on visible pages must re-sample the wallpaper as they slide
            val first = l / width
            getChildAt(first)?.invalidateGlass()
            getChildAt(first + 1)?.invalidateGlass()
        }
    }

    fun snapToPage(page: Int, velocityX: Float = 0f, animate: Boolean = true) {
        val target = page.coerceIn(0, maxOf(0, childCount - 1))
        val changed = target != currentPage
        currentPage = target
        if (!animate || width == 0) { spring.cancel(); scrollTo(target * width, 0) }
        else { spring.spring = Springs.force(Springs.Preset(Springs.PAGE_STIFFNESS, Springs.PAGE_DAMPING)); spring.setStartVelocity(-velocityX); spring.animateToFinalPosition((target * width).toFloat()) }
        if (changed) { Haptics.select(this); listener?.onPageSelected(target) }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; dragging = false
                blocked = listener?.shouldBlockIntercept(e.x, e.y) == true
                if (spring.isRunning) { spring.cancel(); dragging = true; startTracking(e); rawScroll = scrollX.toFloat(); return true }
            }
            MotionEvent.ACTION_MOVE -> {
                if (blocked) return false
                val dx = e.x - downX; val dy = e.y - downY
                if (abs(dx) > slop && abs(dx) > abs(dy) * 1.2f) {
                    dragging = true; lastX = e.x; startTracking(e); rawScroll = scrollX.toFloat()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    private fun startTracking(e: MotionEvent) {
        velocity?.recycle(); velocity = VelocityTracker.obtain(); velocity?.addMovement(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        velocity?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y
                postDelayed(emptyLongPress, ViewConfiguration.getLongPressTimeout().toLong() + 150)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(emptyLongPress)
                    if (abs(e.x - downX) > slop) { dragging = true; lastX = e.x; startTracking(e); rawScroll = scrollX.toFloat() } else return true
                }
                val dx = lastX - e.x
                lastX = e.x
                val max = (childCount - 1) * width
                var nx = scrollX + dx
                if (nx < 0 || nx > max) {
                    // iOS rubber band: resistance grows with the distance already pulled past the edge
                    val over = if (scrollX < 0) -scrollX else if (scrollX > max) scrollX - max else 0
                    val k = 1f / (1f + over * 0.55f / width)
                    nx = scrollX + dx * k * k
                }
                scrollTo(nx.roundToInt(), 0)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(emptyLongPress)
                if (!dragging) {
                    if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.y - downY) < slop) listener?.onEmptyTap()
                    return true
                }
                dragging = false
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                velocity?.recycle(); velocity = null
                val max = (childCount - 1) * width
                if (scrollX > max + width * 0.16f || (scrollX > max && vx < -minFling * 2)) {
                    listener?.onOverscrollPastEnd()
                    snapToPage(childCount - 1)
                    return true
                }
                val pos = scrollX / width.toFloat()
                val target = when {
                    vx < -minFling -> kotlin.math.floor(pos).toInt() + 1
                    vx > minFling -> kotlin.math.ceil(pos).toInt() - 1
                    else -> pos.roundToInt()
                }
                snapToPage(target, vx)
            }
        }
        return true
    }

    fun pageAt(i: Int): View? = getChildAt(i)
}
