package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.liquidos.launcher.core.PinStore
import com.liquidos.launcher.core.Passcodes
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.Sounds
import kotlin.math.PI
import kotlin.math.sin

/**
 * The iOS passcode screen: a title, a row of 4 or 6 dots, a 3×4 keypad of glass circles (digits with their letters) and
 * "Emergency" / "Cancel" ⇄ "Delete" underneath, over the blurred wallpaper.
 *
 *  • [Mode.VERIFY] asks for the stored passcode. A wrong code shakes the dots (a damped side-to-side wobble with a heavy
 *    haptic), counts the failure ("2 Failed Passcode Attempts") and, from the 5th, locks the pad for a growing time.
 *  • [Mode.SET] asks twice. The dots and title slide out to the left and the confirmation slides in from the right; a
 *    mismatch shakes, then slides back to the first step.
 *
 * Used for the Lock Screen unlock (with [onEmergency]) and the Digital-Detox passcode.
 */
class PinPadView(context: Context, private val mode: Mode, private val onDone: (Boolean) -> Unit) : FrameLayout(context) {
    enum class Mode { VERIFY, SET }

    /** Which passcode is being checked or set. */
    var store: PinStore = Passcodes.detox
        set(v) { field = v; syncDigits(); applyLockout() }
    /** Length (4 or 6) of a passcode being created. A stored passcode always uses its own length. */
    var newLength = 4
        set(v) { field = if (v == 6) 6 else 4; syncDigits() }
    /** Shows "Emergency" bottom-left and calls this when it is tapped. */
    var onEmergency: (() -> Unit)? = null
        set(v) { field = v; emergency.visibility = if (v != null) View.VISIBLE else View.GONE; requestLayout() }
    var showWallpaper = true
        set(v) { field = v; wallpaper.visibility = if (v) View.VISIBLE else View.GONE }

    private val wallpaper = WallpaperView(context).apply { blurred = true; dim = 0.45f }
    private val title = TextView(context)
    private val status = TextView(context)
    private val dots = DotsView(context)
    private val keys = ArrayList<KeyView>()
    private val emergency = TextView(context)
    private val action = TextView(context)
    private val stage: List<View> get() = listOf(title, dots, status)

    private var entry = ""
    private var first: String? = null
    private var step = 0
    private var busy = false
    private var locked = false
    private var message: String? = null
    private var playedIn = false

    private val digits: Int get() = if (mode == Mode.SET) newLength else store.length
    private val tickLock = Runnable { applyLockout() }

    init {
        isClickable = true
        addView(wallpaper, LayoutParams(-1, -1))
        for (v in listOf(title, status, emergency, action)) {
            v.setTextColor(0xFFFFFFFF.toInt()); v.gravity = Gravity.CENTER
            v.typeface = Fonts.regular
        }
        title.typeface = Fonts.medium
        status.setTextColor(0xE6FFFFFF.toInt())
        emergency.text = "Emergency"; emergency.visibility = View.GONE
        action.text = "Cancel"
        addView(title); addView(dots); addView(status)
        val letters = arrayOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
        for (k in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")) {
            val key = KeyView(context, k, if (k == "0") "" else letters[k.toInt() - 1])
            keys.add(key); addView(key)
        }
        addView(emergency); addView(action)
        emergency.setOnClickListener { Haptics.tick(this); onEmergency?.invoke() }
        action.setOnClickListener {
            if (busy) return@setOnClickListener
            Haptics.tick(this)
            if (entry.isNotEmpty()) { entry = entry.dropLast(1); dots.invalidate(); syncAction() } else onDone(false)
        }
        title.text = baseTitle()
        syncAction()
    }

    private fun baseTitle() = when {
        mode == Mode.VERIFY -> "Enter Passcode"
        step == 0 -> "Enter a Passcode"
        else -> "Re-enter your Passcode"
    }

    private fun syncDigits() {
        if (entry.length > digits) entry = ""
        dots.invalidate()
    }

    private fun syncAction() { action.text = if (entry.isEmpty()) "Cancel" else "Delete" }

    // ------------------------------------------------------------------------------------ layout
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun place(v: View, x: Int, y: Int, vw: Int, vh: Int) {
            v.measure(MeasureSpec.makeMeasureSpec(vw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(vh, MeasureSpec.EXACTLY))
            v.layout(x, y, x + vw, y + vh)
        }
        place(wallpaper, 0, 0, w, h)
        val titleSize = w * 0.046f
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSize)
        status.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSize * 0.8f)
        val labelSize = w * 0.04f
        emergency.setTextSize(TypedValue.COMPLEX_UNIT_PX, labelSize); action.setTextSize(TypedValue.COMPLEX_UNIT_PX, labelSize)

        val titleY = (h * 0.15f).toInt()
        place(title, 0, titleY, w, (titleSize * 1.8f).toInt())
        val dotsH = (w * 0.07f).toInt()
        val dotsY = titleY + (titleSize * 1.8f).toInt() + (h * 0.012f).toInt()
        place(dots, 0, dotsY, w, dotsH)
        place(status, 0, dotsY + dotsH + (h * 0.008f).toInt(), w, (titleSize * 1.6f).toInt())

        // keypad: fills the space between the dots and the bottom labels
        val gap = w * 0.04f
        val top = dotsY + dotsH + (h * 0.075f)
        val bottom = h * 0.86f
        val d = minOf(w * 0.195f, (bottom - top - gap * 3) / 4f)
        val padW = d * 3 + gap * 2
        val x0 = (w - padW) / 2f
        val y0 = top + ((bottom - top) - (d * 4 + gap * 3)) / 2f
        for (key in keys) {
            val digit = key.digit.toInt()
            val (col, row) = if (digit == 0) 1 to 3 else ((digit - 1) % 3) to ((digit - 1) / 3)
            place(key, (x0 + col * (d + gap)).toInt(), (y0 + row * (d + gap)).toInt(), d.toInt(), d.toInt())
        }
        val labelsY = (y0 + d * 4 + gap * 3 + (h - (y0 + d * 4 + gap * 3)) * 0.42f).toInt()
        val lh = (labelSize * 3).toInt()
        place(emergency, (x0 - gap).toInt(), labelsY - lh / 2, (d * 1.5f).toInt(), lh)
        place(action, (x0 + padW - d * 1.5f + gap).toInt(), labelsY - lh / 2, (d * 1.5f).toInt(), lh)
        if (!playedIn && isAttachedToWindow) playIn()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyLockout()
        if (!playedIn) post { playIn() }
    }

    override fun onDetachedFromWindow() { removeCallbacks(tickLock); super.onDetachedFromWindow() }

    /** The pad rises into place and fades in, like the passcode screen appearing after a swipe-up. */
    fun playIn() {
        if (playedIn || width == 0) return
        playedIn = true
        val rise = height * 0.045f
        val groups: List<View> = stage + keys + listOf(emergency, action)
        for ((i, v) in groups.withIndex()) {
            v.alpha = 0f; v.translationY = rise
            v.animate().alpha(if (v is KeyView && locked) 0.35f else 1f).translationY(0f)
                .setStartDelay(if (Prefs.reduceMotion) 0L else (i * 8L).coerceAtMost(70L))
                .setDuration(A11y.ms(320)).setInterpolator(DecelerateInterpolator(1.8f)).start()
        }
    }

    // ------------------------------------------------------------------------------------ input
    private fun press(d: String) {
        if (busy || locked || entry.length >= digits) return
        entry += d
        dots.pop(entry.length - 1); syncAction()
        Haptics.tick(this); Sounds.keyClick()
        if (entry.length == digits) { busy = true; postDelayed({ complete() }, 150) }
    }

    private fun complete() {
        when (mode) {
            Mode.VERIFY -> if (store.check(entry)) { store.resetFailures(); onDone(true) } else { store.registerFailure(); wrong(null) }
            Mode.SET -> if (step == 0) {
                first = entry
                slide(forward = true) { step = 1; entry = ""; title.text = baseTitle(); message = null; status.text = ""; dots.invalidate(); syncAction() }
            } else if (first == entry) {
                store.set(entry)
                animate().alpha(0f).setDuration(A11y.ms(160)).withEndAction { onDone(true) }.start()
            } else {
                shake { slide(forward = false) { step = 0; first = null; entry = ""; title.text = "Passcodes did not match. Try again."; dots.invalidate(); syncAction() } }
            }
        }
    }

    private fun wrong(msg: String?) {
        message = msg
        shake {
            entry = ""; dots.invalidate(); syncAction(); busy = false
            applyLockout()
        }
    }

    /** iOS's rejection: the dots swing side to side with a damped sine, three and a bit swings in half a second. */
    private fun shake(then: () -> Unit) {
        Haptics.heavy(this)
        if (Prefs.hapticsEnabled) try { (context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator)?.vibrate(android.os.VibrationEffect.createOneShot(120, 200)) } catch (_: Throwable) { }
        if (Prefs.reduceMotion) { then(); return }
        val amp = width * 0.05f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            addUpdateListener {
                val t = it.animatedValue as Float
                dots.translationX = amp * sin(2.0 * PI * 3.3 * t).toFloat() * (1f - t) * (1f - t)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { dots.translationX = 0f; then() }
            })
            start()
        }
    }

    /** Title + dots + status slide out (left when going forward) and the next step slides in from the other side. */
    private fun slide(forward: Boolean, swap: () -> Unit) {
        if (Prefs.reduceMotion) { swap(); busy = false; return }
        val dist = width * 0.5f * (if (forward) -1f else 1f)
        val out = A11y.ms(170)
        for (v in stage) v.animate().translationX(dist).alpha(0f).setDuration(out).setInterpolator(AccelerateInterpolator()).start()
        postDelayed({
            swap()
            for (v in stage) {
                v.translationX = -dist; v.alpha = 0f
                v.animate().translationX(0f).alpha(1f).setDuration(A11y.ms(280)).setInterpolator(DecelerateInterpolator(1.7f)).start()
            }
            busy = false
        }, out)
    }

    /** Shows the failure count and, after 5 wrong tries, the "Unavailable – try again in …" state with a live countdown. */
    private fun applyLockout() {
        removeCallbacks(tickLock)
        if (mode != Mode.VERIFY) { return }
        val ms = store.lockRemainingMs()
        val nowLocked = ms > 0
        if (nowLocked != locked) for (k in keys) k.animate().alpha(if (nowLocked) 0.35f else 1f).setDuration(200).start()
        locked = nowLocked
        if (locked) {
            title.text = "Unavailable"
            status.text = "Try again in ${PinStore.describe(ms)}"
            dots.visibility = View.INVISIBLE
            postDelayed(tickLock, 1000)
        } else {
            title.text = baseTitle()
            dots.visibility = View.VISIBLE
            val f = store.failures
            status.text = message ?: if (f > 0) "$f Failed Passcode Attempt${if (f == 1) "" else "s"}" else ""
        }
    }

    // ------------------------------------------------------------------------------------ parts
    private inner class DotsView(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var popIndex = -1
        private var popValue = 1f
        fun pop(index: Int) {
            popIndex = index
            if (Prefs.reduceMotion) { popValue = 1f; invalidate(); return }
            ValueAnimator.ofFloat(0.55f, 1f).apply {
                duration = 110
                addUpdateListener { popValue = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        override fun onDraw(c: Canvas) {
            val n = digits
            val r = height * 0.24f
            val gap = if (n == 6) r * 4.2f else r * 5.2f
            var x = width / 2f - gap * (n - 1) / 2f
            p.strokeWidth = maxOf(1f, r * 0.17f)
            for (i in 0 until n) {
                val filled = i < entry.length
                p.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
                p.color = 0xFFFFFFFF.toInt()
                val k = if (filled && i == popIndex) popValue else 1f
                c.drawCircle(x, height / 2f, r * k, p)
                x += gap
            }
        }
    }

    private inner class KeyView(ctx: Context, val digit: String, private val letters: String) : LiquidGlassView(ctx) {
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.light }
        private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.medium }
        init { circle = true; isClickable = true; setOnClickListener { press(digit) } }
        override fun setPressed(pressed: Boolean) { super.setPressed(pressed); highlight = if (pressed) 0.85f else 0f }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val d = height.toFloat()
            tp.textSize = d * 0.5f
            val shift = if (letters.isEmpty()) 0f else d * 0.07f
            val fm = tp.fontMetrics
            canvas.drawText(digit, width / 2f, height / 2f - (fm.ascent + fm.descent) / 2 - shift, tp)
            if (letters.isNotEmpty()) {
                lp.textSize = d * 0.14f; lp.letterSpacing = 0.18f
                canvas.drawText(letters, width / 2f, height / 2f + d * 0.27f, lp)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent?) = true
}
