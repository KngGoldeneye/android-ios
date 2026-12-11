package com.liquidos.launcher.overlay

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.DeviceProfile
import com.liquidos.launcher.ui.invalidateGlass
import kotlin.math.abs

/** What overlays may ask of the home activity. */
interface OverlayHost {
    val profile: DeviceProfile
    fun launch(app: AppInfo, from: View?)
    fun startIntentSafely(intent: android.content.Intent)
    fun onOverlayClosed(o: SystemOverlay)
    fun onOverlayOpened(o: SystemOverlay)
    fun requestPermission(permission: String)
    fun setWindowBrightness(value: Float)
    /** Asks Android to dismiss the keyguard (PIN/pattern if secure). */
    fun requestUnlock(onResult: (Boolean) -> Unit)
    fun openOverlay(kind: String)
    fun showActionSheet(title: String?, actions: List<ActionSheetOverlay.Action>)
}

/**
 * Base for every iOS system surface (Control Center, Lock Screen, Spotlight, App Library, folders…).
 * Driven by one `progress` value (0 hidden … 1 shown) so it can follow the finger and then settle
 * on a critically damped AndroidX spring.
 */
abstract class SystemOverlay(context: Context, val host: OverlayHost) : FrameLayout(context) {

    enum class Dismiss { NONE, UP, DOWN, RIGHT, LEFT }

    open val dismissDirection = Dismiss.UP
    open val dismissDistance: Float get() = height * 0.5f
    open val stiffness: Float get() = com.liquidos.launcher.ui.Springs.OVERLAY.k
    /** Overlays that sit "above" others (Control Center over Lock Screen). */
    open val zLevel = 1

    var progress = 0f
        set(v) {
            field = v
            applyProgress(v)
            invalidateGlass()
            visibility = if (v <= 0.001f && !targetOpen) View.GONE else View.VISIBLE
        }

    private var typoDone = false
    var targetOpen = false; private set
    val isOpen: Boolean get() = targetOpen

    private val prop = object : FloatPropertyCompat<SystemOverlay>("progress") {
        override fun getValue(o: SystemOverlay) = o.progress
        override fun setValue(o: SystemOverlay, v: Float) { o.progress = v }
    }
    private val spring = SpringAnimation(this, prop).apply {
        setMinimumVisibleChange(0.002f)
        addEndListener { _, canceled, value, _ ->
            if (!canceled && value <= 0.001f && !targetOpen) { visibility = View.GONE; onClosed(); host.onOverlayClosed(this@SystemOverlay) }
        }
    }

    init { visibility = View.GONE; isClickable = true }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyProgress(progress)
    }

    abstract fun applyProgress(p: Float)
    open fun onWillOpen() {}
    open fun onOpened() {}
    open fun onWillClose() {}
    open fun onClosed() {}
    /** Return false where a dismiss drag must not start (sliders, scrolling lists…). */
    open fun canStartDismiss(x: Float, y: Float): Boolean = true

    fun open(velocity: Float = 0f) {
        val was = targetOpen
        targetOpen = true
        visibility = View.VISIBLE
        if (!was) { if (!typoDone) { typoDone = true; com.liquidos.launcher.ui.Typo.applyTree(this) }; onWillOpen(); host.onOverlayOpened(this) }
        spring.setSpring(SpringForce(1f).setDampingRatio(com.liquidos.launcher.ui.Springs.OVERLAY.d).setStiffness(stiffness))
        spring.setStartVelocity(velocity)
        spring.start()
        postDelayed({ if (targetOpen) onOpened() }, 220)
    }

    /** Return true to veto a close request (the overlay keeps itself open and handles it). */
    open fun onCloseRequested(): Boolean = false

    fun close(velocity: Float = 0f) {
        if (!targetOpen && progress == 0f) return
        if (onCloseRequested()) return
        targetOpen = false
        onWillClose()
        spring.setSpring(SpringForce(0f).setDampingRatio(1f).setStiffness(stiffness))
        spring.setStartVelocity(velocity)
        spring.start()
    }

    fun closeImmediately() {
        spring.cancel(); targetOpen = false; progress = 0f; visibility = View.GONE; onClosed(); host.onOverlayClosed(this)
    }

    fun openImmediately() {
        spring.cancel(); val was = targetOpen; targetOpen = true; if (!was) { onWillOpen(); host.onOverlayOpened(this) }
        progress = 1f; onOpened()
    }

    /** Interactive drag while opening from a system gesture. */
    fun dragTo(p: Float) {
        spring.cancel()
        if (!targetOpen) { targetOpen = true; visibility = View.VISIBLE; onWillOpen(); host.onOverlayOpened(this) }
        progress = p.coerceIn(0f, 1.08f)
    }

    /** Finish a gesture: velocity in progress-units per second. */
    fun settle(velocity: Float) {
        if (velocity > 1.2f || (velocity > -1.2f && progress > 0.4f)) open(velocity) else close(velocity)
    }

    open fun onBackPressed(): Boolean { close(); return true }

    // ---------------- dismiss gesture
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f; private var downY = 0f
    private var dismissing = false
    private var startProgress = 1f
    private var vt: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (dismissDirection == Dismiss.NONE) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; dismissing = false
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val d = delta(e)
                val cross = if (dismissDirection == Dismiss.UP || dismissDirection == Dismiss.DOWN) abs(e.x - downX) else abs(e.y - downY)
                if (d > slop && d > cross * 1.3f && canStartDismiss(downX, downY)) {
                    dismissing = true; startProgress = progress
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    private fun delta(e: MotionEvent): Float = when (dismissDirection) {
        Dismiss.UP -> downY - e.y
        Dismiss.DOWN -> e.y - downY
        Dismiss.RIGHT -> e.x - downX
        Dismiss.LEFT -> downX - e.x
        Dismiss.NONE -> 0f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dismissing) {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = e.x; downY = e.y; vt?.recycle(); vt = VelocityTracker.obtain()
                longPressed = false; postDelayed(longPressRun, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            if (e.actionMasked == MotionEvent.ACTION_MOVE && (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) removeCallbacks(longPressRun)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) removeCallbacks(longPressRun)
            vt?.addMovement(e)
            if (e.actionMasked == MotionEvent.ACTION_MOVE && dismissDirection != Dismiss.NONE) {
                val d = delta(e)
                if (d > slop && canStartDismiss(downX, downY)) { dismissing = true; startProgress = progress }
            }
            if (e.actionMasked == MotionEvent.ACTION_UP && !dismissing && !longPressed) onBackgroundTap(e.x, e.y)
            if (!dismissing) return true
        }
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> dragTo(startProgress - delta(e) / dismissDistance)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dismissing = false
                vt?.computeCurrentVelocity(1000)
                val v = when (dismissDirection) {
                    Dismiss.UP -> vt?.yVelocity ?: 0f
                    Dismiss.DOWN -> -(vt?.yVelocity ?: 0f)
                    Dismiss.RIGHT -> -(vt?.xVelocity ?: 0f)
                    Dismiss.LEFT -> vt?.xVelocity ?: 0f
                    Dismiss.NONE -> 0f
                } / dismissDistance
                settle(v)
            }
        }
        return true
    }

    /** Tap on empty overlay area. */
    open fun onBackgroundTap(x: Float, y: Float) {}
    /** Press-and-hold on empty background (not on a child that handles touches). */
    open fun onBackgroundLongPress(x: Float, y: Float) {}
    private var longPressed = false
    private val longPressRun = Runnable { longPressed = true; onBackgroundLongPress(downX, downY) }
}

/** Dictation for the launcher's keyboard: the mic key starts/stops Android's recognizer and inserts what it hears. */
fun com.liquidos.launcher.ui.IosKeyboardView.bindDictation(host: OverlayHost, insert: (String) -> Unit) {
    onDictate = {
        val ctx = context
        if (com.liquidos.launcher.core.Dictation.listening) com.liquidos.launcher.core.Dictation.stop()
        else if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            host.requestPermission(android.Manifest.permission.RECORD_AUDIO)
            android.widget.Toast.makeText(ctx, "Allow the microphone, then tap the mic again", android.widget.Toast.LENGTH_LONG).show()
        } else if (!com.liquidos.launcher.core.Dictation.available(ctx)) {
            android.widget.Toast.makeText(ctx, "Speech recognition isn't available on this phone", android.widget.Toast.LENGTH_SHORT).show()
        } else com.liquidos.launcher.core.Dictation.start(ctx, { t -> insert(t) }, { on -> dictating = on })
    }
}
