package com.liquidos.launcher.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import com.liquidos.launcher.overlay.SystemOverlay
import kotlin.math.abs

/**
 * Root of the home window and the system-gesture router:
 *  • swipe down from the top-right edge  → Control Center (follows the finger)
 *  • swipe down from the top-left/centre → Lock Screen / Notification Center cover
 *  • swipe down anywhere mid-screen      → Spotlight
 *  • swipe up from the home indicator    → Home (fast) or App Switcher (swipe up and hold)
 *  • swipe right from the left edge      → back / dismiss the top overlay (iOS edge swipe)
 */
class GestureRootLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {

    enum class HomeResult { HOME, SWITCHER, CANCEL }

    interface Router {
        fun topZoneHeight(): Int
        fun bottomZoneHeight(): Int
        fun beginTopGesture(rightSide: Boolean): SystemOverlay?
        fun beginSpotlightGesture(): SystemOverlay?
        fun homeGestureAllowed(): Boolean
        fun onHomeGestureProgress(dy: Float, armed: Boolean)
        fun onHomeGestureEnd(result: HomeResult)
        fun onEdgeBack(): Boolean
        fun edgeBackAvailable(): Boolean
    }

    var router: Router? = null

    /**
     * While an icon is being dragged the controller owns the touch stream: the dragged view is moved between
     * the dock and the pages (removed and re-created), which would otherwise cancel the gesture half-way.
     */
    var dragSink: ((MotionEvent) -> Unit)? = null

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val sink = dragSink
        if (sink != null && e.actionMasked != MotionEvent.ACTION_DOWN) {
            sink(e)
            return true
        }
        return super.dispatchTouchEvent(e)
    }

    private enum class Mode { NONE, TOP_OVERLAY, SPOTLIGHT, HOME, EDGE_BACK }
    private var mode = Mode.NONE
    private var zone = 0 // 0 mid, 1 top-left, 2 top-right, 3 bottom, 4 left edge
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f; private var downY = 0f
    private var overlay: SystemOverlay? = null
    private var vt: VelocityTracker? = null
    private var lastY = 0f; private var lastT = 0L; private var stillSince = 0L; private var armed = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        val r = router ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; mode = Mode.NONE; armed = false; stillSince = 0L
                zone = when {
                    e.y >= height - r.bottomZoneHeight() -> 3
                    e.y <= r.topZoneHeight() -> if (e.x > width * 0.6f) 2 else 1
                    e.x <= width * 0.04f -> 4
                    else -> 0
                }
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dx = e.x - downX; val dy = e.y - downY
                when (zone) {
                    3 -> if (-dy > slop && abs(dy) > abs(dx) && r.homeGestureAllowed()) return start(Mode.HOME, e)
                    1, 2 -> if (dy > slop && abs(dy) > abs(dx)) {
                        overlay = r.beginTopGesture(zone == 2)
                        if (overlay != null) return start(Mode.TOP_OVERLAY, e)
                    }
                    4 -> if (dx > slop * 2 && abs(dx) > abs(dy) * 1.5f && r.edgeBackAvailable()) return start(Mode.EDGE_BACK, e)
                    0 -> if (dy > slop * 2 && abs(dy) > abs(dx) * 1.6f) {
                        overlay = r.beginSpotlightGesture()
                        if (overlay != null) return start(Mode.SPOTLIGHT, e)
                    }
                }
            }
        }
        return false
    }

    private fun start(m: Mode, e: MotionEvent): Boolean {
        mode = m; downY = e.y; downX = e.x; lastY = e.y; lastT = e.eventTime
        return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (mode == Mode.NONE) return false
        vt?.addMovement(e)
        val r = router ?: return false
        val dy = e.y - downY
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> when (mode) {
                Mode.TOP_OVERLAY -> overlay?.dragTo(dy / (height * 0.42f))
                Mode.SPOTLIGHT -> overlay?.dragTo(dy / dp(150f))
                Mode.HOME -> {
                    // "swipe up and hold" arms the App Switcher
                    val dt = (e.eventTime - lastT).coerceAtLeast(1)
                    val speed = abs(e.y - lastY) / dt
                    lastY = e.y; lastT = e.eventTime
                    if (-dy > height * 0.1f && speed < 0.12f) {
                        if (stillSince == 0L) stillSince = e.eventTime
                        if (!armed && e.eventTime - stillSince > 180) { armed = true; Haptics.heavy(this) }
                    } else if (speed > 0.4f) stillSince = 0L
                    r.onHomeGestureProgress(-dy, armed)
                }
                else -> {}
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.computeCurrentVelocity(1000)
                val vy = vt?.yVelocity ?: 0f
                val vx = vt?.xVelocity ?: 0f
                when (mode) {
                    Mode.TOP_OVERLAY -> overlay?.settle(vy / (height * 0.42f))
                    Mode.SPOTLIGHT -> overlay?.settle(vy / dp(150f))
                    Mode.HOME -> r.onHomeGestureEnd(when {
                        e.actionMasked == MotionEvent.ACTION_CANCEL -> HomeResult.CANCEL
                        armed && vy > -1500f -> HomeResult.SWITCHER
                        -dy > height * 0.05f || vy < -900f -> HomeResult.HOME
                        else -> HomeResult.CANCEL
                    })
                    Mode.EDGE_BACK -> if (e.x - downX > width * 0.18f || vx > 900f) r.onEdgeBack()
                    else -> {}
                }
                mode = Mode.NONE; overlay = null
            }
        }
        return true
    }
}
