package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.liquidos.launcher.core.EmergencyNumbers
import com.liquidos.launcher.core.MedicalId
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.Sounds
import kotlin.math.PI
import kotlin.math.sin

/** A round glass keypad key: a big digit with its letters under it. Shared by the Emergency dialer. */
class GlassKey(ctx: Context, val label: String, private val letters: String = "", private val onPress: (String) -> Unit) : LiquidGlassView(ctx) {
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.light }
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.medium }
    init { circle = true; isClickable = true; setOnClickListener { Haptics.tick(this); Sounds.keyClick(); onPress(label) } }
    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); highlight = if (pressed) 0.85f else 0f }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = height.toFloat()
        tp.textSize = d * (if (label == "*") 0.62f else 0.5f)
        val shift = if (letters.isEmpty()) 0f else d * 0.07f
        val fm = tp.fontMetrics
        val star = if (label == "*") d * 0.1f else 0f
        canvas.drawText(label, width / 2f, height / 2f - (fm.ascent + fm.descent) / 2 - shift + star, tp)
        if (letters.isNotEmpty()) {
            lp.textSize = d * 0.14f; lp.letterSpacing = 0.18f
            canvas.drawText(letters, width / 2f, height / 2f + d * 0.27f, lp)
        }
    }
}

/** The green call button: a circle with a drawn handset. */
class CallButtonView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var enabledLook = true
        set(v) { field = v; alpha = if (v) 1f else 0.45f }
    init { isClickable = true }
    override fun onDraw(c: Canvas) {
        val d = minOf(width, height).toFloat(); val cx = width / 2f; val cy = height / 2f
        p.style = Paint.Style.FILL; p.color = if (isPressed) 0xFF2BA84A.toInt() else 0xFF34C759.toInt()
        c.drawCircle(cx, cy, d / 2f, p)
        // handset: a thick arc with two blunt ends, rotated so the earpiece is up-left
        c.save(); c.rotate(-45f, cx, cy)
        p.style = Paint.Style.STROKE; p.strokeWidth = d * 0.13f; p.strokeCap = Paint.Cap.ROUND; p.color = 0xFFFFFFFF.toInt()
        val r = d * 0.2f
        c.drawArc(cx - r, cy - r * 0.55f, cx + r, cy + r * 1.45f, 205f, 130f, false, p)
        p.style = Paint.Style.FILL
        val e = d * 0.1f
        c.drawRoundRect(cx - r - e * 0.8f, cy + r * 0.05f - e * 0.4f, cx - r + e * 1.1f, cy + r * 0.05f + e * 1.6f, e * 0.5f, e * 0.5f, p)
        c.drawRoundRect(cx + r - e * 1.1f, cy + r * 0.05f - e * 0.4f, cx + r + e * 0.8f, cy + r * 0.05f + e * 1.6f, e * 0.5f, e * 0.5f, p)
        c.restore()
    }
    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }
}

/**
 * iOS "Emergency" screen: a keypad that only dials emergency numbers, the local number suggested when empty, and a red
 * Medical ID button. Dialling opens Android's dialer with the number filled in (Android doesn't let an app place the call itself).
 */
class EmergencyDialerView(
    ctx: Context,
    private val showMedicalId: Boolean,
    private val onCancel: () -> Unit,
    private val onMedicalId: () -> Unit,
    private val onDial: (String) -> Unit
) : FrameLayout(ctx) {

    private val wallpaper = WallpaperView(ctx).apply { blurred = true; dim = 0.55f }
    private val caption = TextView(ctx)
    private val number = TextView(ctx)
    private val hint = TextView(ctx)
    private val cancel = TextView(ctx)
    private val medical = TextView(ctx)
    private val delete = TextView(ctx)
    private val call = CallButtonView(ctx)
    private val keys = ArrayList<GlassKey>()
    private var typed = ""
    private var tried = false

    init {
        isClickable = true
        addView(wallpaper, LayoutParams(-1, -1))
        caption.text = "Emergency"; caption.typeface = Fonts.medium
        number.typeface = Fonts.light; hint.typeface = Fonts.regular
        for (t in listOf(caption, number, hint, cancel, medical, delete)) { t.setTextColor(0xFFFFFFFF.toInt()); t.gravity = Gravity.CENTER }
        hint.setTextColor(0xCCFFFFFF.toInt())
        cancel.text = "Cancel"; cancel.typeface = Fonts.regular
        medical.text = "Medical ID"; medical.setTextColor(0xFFFF453A.toInt()); medical.typeface = Fonts.medium
        medical.visibility = if (showMedicalId) View.VISIBLE else View.GONE
        delete.text = "Delete"; delete.typeface = Fonts.regular; delete.visibility = View.INVISIBLE
        for (v in listOf(caption, number, hint, cancel, medical, delete, call)) addView(v)
        val letters = mapOf("2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO", "7" to "PQRS", "8" to "TUV", "9" to "WXYZ")
        for (k in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")) {
            val key = GlassKey(ctx, k, letters[k].orEmpty()) { press(it) }
            keys.add(key); addView(key)
        }
        cancel.setOnClickListener { Haptics.tick(this); onCancel() }
        medical.setOnClickListener { Haptics.tick(this); onMedicalId() }
        delete.setOnClickListener { Haptics.tick(this); if (typed.isNotEmpty()) { typed = typed.dropLast(1); refresh() } }
        call.setOnClickListener { dial() }
        refresh()
    }

    private fun press(k: String) { if (typed.length < 8) { typed += k; tried = false; refresh() } }

    private fun refresh() {
        number.text = typed
        val ok = EmergencyNumbers.isDialable(context, typed)
        call.enabledLook = ok
        delete.visibility = if (typed.isEmpty()) View.INVISIBLE else View.VISIBLE
        hint.text = when {
            typed.isEmpty() -> "Emergency number: ${EmergencyNumbers.local(context)}"
            tried && !ok -> "Only emergency numbers can be dialled here"
            else -> ""
        }
    }

    private fun dial() {
        if (EmergencyNumbers.isDialable(context, typed)) { Haptics.confirm(this); onDial(typed); return }
        tried = true; refresh(); Haptics.heavy(this)
        if (typed.isNotEmpty()) ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            addUpdateListener { val t = it.animatedValue as Float; number.translationX = width * 0.035f * sin(2 * PI * 3 * t).toFloat() * (1 - t) }
            start()
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun place(v: View, x: Int, y: Int, vw: Int, vh: Int) {
            v.measure(MeasureSpec.makeMeasureSpec(vw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(vh, MeasureSpec.EXACTLY)); v.layout(x, y, x + vw, y + vh)
        }
        place(wallpaper, 0, 0, w, h)
        val small = w * 0.04f
        for (v in listOf(cancel, medical, delete)) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, small)
        caption.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.046f)
        number.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.1f)
        hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.034f)
        val topBar = (h * 0.07f).toInt()
        place(cancel, (w * 0.04f).toInt(), topBar, (w * 0.25f).toInt(), (small * 3).toInt())
        place(medical, w - (w * 0.04f).toInt() - (w * 0.3f).toInt(), topBar, (w * 0.3f).toInt(), (small * 3).toInt())
        place(caption, (w * 0.3f).toInt(), topBar, (w * 0.4f).toInt(), (small * 3).toInt())
        val numY = (h * 0.15f).toInt()
        place(number, 0, numY, w, (w * 0.16f).toInt())
        place(hint, 0, numY + (w * 0.16f).toInt(), w, (w * 0.08f).toInt())
        val gap = w * 0.04f
        val top = numY + w * 0.27f
        val bottom = h * 0.855f
        val d = minOf(w * 0.185f, (bottom - top - gap * 3) / 4f)
        val x0 = (w - (d * 3 + gap * 2)) / 2f
        val y0 = top + ((bottom - top) - (d * 4 + gap * 3)) / 2f
        for ((i, k) in keys.withIndex()) place(k, (x0 + (i % 3) * (d + gap)).toInt(), (y0 + (i / 3) * (d + gap)).toInt(), d.toInt(), d.toInt())
        val rowY = (y0 + d * 4 + gap * 3 + (h - (y0 + d * 4 + gap * 3) - d * 0.9f) * 0.45f).toInt()
        val cd = (d * 0.9f).toInt()
        place(call, (w - cd) / 2, rowY, cd, cd)
        place(delete, (x0 + d * 3 + gap * 2 - d * 1.2f).toInt(), rowY + cd / 2 - (small * 1.5f).toInt(), (d * 1.2f).toInt(), (small * 3).toInt())
    }

    override fun onTouchEvent(event: MotionEvent?) = true
}

/** iOS Medical ID sheet, read-only: shown from the Emergency screen so first responders can see it without unlocking. */
class MedicalIdSheet(ctx: Context, private val onDone: () -> Unit, private val onCall: (String) -> Unit) : FrameLayout(ctx) {
    init {
        isClickable = true
        setBackgroundColor(0xFFF2F2F7.toInt())
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(8f), dpi(16f), dpi(40f)) }
        val bar = FrameLayout(ctx)
        val done = TextView(ctx).apply { text = "Done"; textSize = 17f; setTextColor(0xFFFF3B30.toInt()); typeface = Fonts.medium; setPadding(0, dpi(10f), dpi(10f), dpi(10f)); setOnClickListener { Haptics.tick(this); onDone() } }
        bar.addView(done, LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
        bar.addView(TextView(ctx).apply { text = "Medical ID"; textSize = 17f; setTextColor(0xFF000000.toInt()); typeface = Fonts.medium }, LayoutParams(-2, -2, Gravity.CENTER))
        col.addView(bar, LinearLayout.LayoutParams(-1, dpi(44f)))

        val m = MedicalId.load()
        if (m.isEmpty) {
            col.addView(TextView(ctx).apply {
                text = "No Medical ID has been set up.\nAdd one in Settings ▸ Medical ID."
                textSize = 15f; setTextColor(0xFF6D6D72.toInt()); gravity = Gravity.CENTER; setPadding(0, dpi(60f), 0, 0)
            })
        } else {
            col.addView(TextView(ctx).apply { text = m.name.ifBlank { "Medical ID" }; textSize = 28f; typeface = Fonts.bold; setTextColor(0xFF000000.toInt()); setPadding(dpi(4f), dpi(10f), 0, dpi(10f)) })
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(18f) }
            }
            fun row(label: String, value: String, red: Boolean = false) {
                if (value.isBlank()) return
                if (card.childCount > 0) card.addView(View(ctx).apply { setBackgroundColor(0xFFE5E5EA.toInt()) }, LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dpi(14f) })
                card.addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dpi(14f), dpi(9f), dpi(14f), dpi(9f))
                    addView(TextView(ctx).apply { text = label; textSize = 12f; setTextColor(0xFF6D6D72.toInt()) })
                    addView(TextView(ctx).apply { text = value; textSize = 16f; setTextColor(if (red) 0xFFFF3B30.toInt() else 0xFF000000.toInt()) })
                })
            }
            row("Date of Birth", m.birthday); row("Medical Conditions", m.conditions); row("Medical Notes", m.notes)
            row("Allergies & Reactions", m.allergies); row("Medications", m.medications)
            row("Blood Type", m.bloodType, red = true); row("Organ Donor", if (m.organDonor) "Yes" else "")
            if (card.childCount > 0) col.addView(card, LinearLayout.LayoutParams(-1, -2))
            if (m.contacts.isNotEmpty()) {
                col.addView(TextView(ctx).apply { text = "EMERGENCY CONTACTS"; textSize = 12f; setTextColor(0xFF6D6D72.toInt()); setPadding(dpi(14f), dpi(18f), 0, dpi(6f)) })
                val cc = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(18f) } }
                for ((i, c) in m.contacts.withIndex()) {
                    if (i > 0) cc.addView(View(ctx).apply { setBackgroundColor(0xFFE5E5EA.toInt()) }, LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dpi(14f) })
                    val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(14f), dpi(9f), dpi(10f), dpi(9f)) }
                    val names = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                    names.addView(TextView(ctx).apply { text = c.name; textSize = 16f; setTextColor(0xFF000000.toInt()) })
                    names.addView(TextView(ctx).apply { text = listOf(c.relation, c.phone).filter { it.isNotBlank() }.joinToString(" · "); textSize = 12f; setTextColor(0xFF6D6D72.toInt()) })
                    line.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
                    line.addView(CallButtonView(ctx).apply { setOnClickListener { Haptics.confirm(this); onCall(c.phone) } }, LinearLayout.LayoutParams(dpi(34f), dpi(34f)))
                    cc.addView(line)
                }
                col.addView(cc, LinearLayout.LayoutParams(-1, -2))
            }
        }
        addView(ScrollView(ctx).apply { addView(col) }, LayoutParams(-1, -1))
    }

    override fun onTouchEvent(event: MotionEvent?) = true
}

/**
 * "Slide to …" control from the iOS Emergency SOS screen: drag the round knob across the pill; let go early and it springs back.
 * The label shimmers while idle.
 */
class SlideToView(
    ctx: Context, private val label: String, private val tint: Int,
    private val knobGlyph: Glyphs.G?, private val knobText: String?, private val onComplete: () -> Unit
) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var knob = 0f
    private var downX = 0f
    private var dragging = false
    private var shimmer = 0f
    private var done = false
    private val shimmerAnim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1900; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { shimmer = it.animatedValue as Float; if (!dragging) invalidate() }
    }
    init { isClickable = true }

    private fun inset() = height * 0.08f
    private fun knobD() = height - inset() * 2
    private fun travel() = (width - inset() * 2 - knobD()).coerceAtLeast(1f)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (!Prefs.reduceMotion) shimmerAnim.start() }
    override fun onDetachedFromWindow() { shimmerAnim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        p.style = Paint.Style.FILL; p.shader = null; p.color = 0x40FFFFFF
        rect.set(0f, 0f, w, h); c.drawRoundRect(rect, h / 2, h / 2, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(1f, dp(0.6f)); p.color = 0x4DFFFFFF
        rect.inset(p.strokeWidth / 2, p.strokeWidth / 2); c.drawRoundRect(rect, h / 2, h / 2, p)
        // label with a moving highlight, fading as the knob travels
        val frac = (knob / travel()).coerceIn(0f, 1f)
        p.style = Paint.Style.FILL; p.typeface = Fonts.regular; p.textAlign = Paint.Align.CENTER; p.textSize = h * 0.3f
        val tx = w / 2f + knobD() * 0.45f
        val tw = p.measureText(label)
        val sx = tx - tw / 2f - tw * 0.4f + (tw * 1.8f) * shimmer
        p.shader = LinearGradient(sx, 0f, sx + tw * 0.6f, 0f, intArrayOf(0x66FFFFFF, 0xFFFFFFFF.toInt(), 0x66FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        p.alpha = (255 * (1f - frac * 1.6f).coerceIn(0f, 1f)).toInt()
        val fm = p.fontMetrics
        c.drawText(label, tx, h / 2f - (fm.ascent + fm.descent) / 2, p)
        p.shader = null; p.alpha = 255
        // knob
        val kx = inset() + knob; val ky = inset()
        p.color = 0xFFFFFFFF.toInt(); p.style = Paint.Style.FILL
        c.drawCircle(kx + knobD() / 2, ky + knobD() / 2, knobD() / 2, p)
        if (knobGlyph != null) Glyphs.draw(c, knobGlyph, kx + knobD() / 2, ky + knobD() / 2, knobD() * 0.5f, tint)
        else if (knobText != null) {
            p.color = tint; p.typeface = Fonts.bold; p.textSize = knobD() * 0.34f; p.textAlign = Paint.Align.CENTER
            val f2 = p.fontMetrics
            c.drawText(knobText, kx + knobD() / 2, ky + knobD() / 2 - (f2.ascent + f2.descent) / 2, p)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (done) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val kx = inset() + knob
                dragging = e.x in (kx - dp(8f))..(kx + knobD() + dp(8f)); downX = e.x - knob
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) { knob = (e.x - downX).coerceIn(0f, travel()); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                if (knob >= travel() * 0.88f && e.actionMasked == MotionEvent.ACTION_UP) {
                    done = true; Haptics.confirm(this)
                    animateKnob(travel()) { onComplete() }
                } else animateKnob(0f, null)
            }
        }
        return true
    }

    private fun animateKnob(to: Float, end: (() -> Unit)?) {
        ValueAnimator.ofFloat(knob, to).apply {
            duration = if (Prefs.reduceMotion) 1 else 220; interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { knob = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { end?.invoke() } })
            start()
        }
    }

    /** Puts the knob back at the start so the slider can be used again. */
    fun reset() { done = false; knob = 0f; invalidate() }
}

/** The SOS countdown: a red pulsing screen with the seconds left and "Stop". Rings a siren while it runs. */
class SosCountdownView(
    ctx: Context, private val number: String, private val seconds: Int,
    private val onStop: () -> Unit, private val onFire: () -> Unit
) : FrameLayout(ctx) {
    private val big = TextView(ctx)
    private val title = TextView(ctx)
    private val sub = TextView(ctx)
    private val stop = TextView(ctx)
    private var left = seconds
    private val tick = object : Runnable {
        override fun run() {
            left--
            if (left <= 0) { onFire(); return }
            big.text = left.toString(); Haptics.heavy(this@SosCountdownView)
            postDelayed(this, 1000)
        }
    }
    private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000; repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            val t = it.animatedValue as Float
            val k = 0.5f - 0.5f * kotlin.math.cos(2 * PI * t).toFloat()
            setBackgroundColor(blend(0xFF3A0A0A.toInt(), 0xFFB3140F.toInt(), k))
        }
    }

    init {
        isClickable = true
        setBackgroundColor(0xFF3A0A0A.toInt())
        title.text = "Emergency Call"; title.setTextColor(0xFFFFFFFF.toInt()); title.typeface = Fonts.medium; title.gravity = Gravity.CENTER
        big.text = seconds.toString(); big.setTextColor(0xFFFFFFFF.toInt()); big.typeface = Fonts.light; big.gravity = Gravity.CENTER
        sub.text = "Calling $number when the countdown ends"; sub.setTextColor(0xCCFFFFFF.toInt()); sub.gravity = Gravity.CENTER
        stop.text = "Stop"; stop.setTextColor(0xFFFFFFFF.toInt()); stop.typeface = Fonts.medium; stop.gravity = Gravity.CENTER
        stop.background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(40f) }
        stop.setOnClickListener { Haptics.confirm(this); stopAll(); onStop() }
        for (v in listOf(title, big, sub, stop)) addView(v)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) + ((b shr s and 0xFF) - (a shr s and 0xFF)) * t).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!Prefs.reduceMotion) pulse.start()
        postDelayed(tick, 1000)
    }

    fun stopAll() { removeCallbacks(tick); pulse.cancel() }
    override fun onDetachedFromWindow() { stopAll(); super.onDetachedFromWindow() }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        fun place(v: View, y: Int, vh: Int, size: Float, x: Int = 0, vw: Int = w) {
            (v as TextView).setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            v.measure(MeasureSpec.makeMeasureSpec(vw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(vh, MeasureSpec.EXACTLY)); v.layout(x, y, x + vw, y + vh)
        }
        place(title, (h * 0.14f).toInt(), (w * 0.12f).toInt(), w * 0.058f)
        place(big, (h * 0.26f).toInt(), (w * 0.5f).toInt(), w * 0.42f)
        place(sub, (h * 0.26f + w * 0.52f).toInt(), (w * 0.14f).toInt(), w * 0.04f)
        val bw = (w * 0.6f).toInt()
        place(stop, (h * 0.8f).toInt(), (w * 0.15f).toInt(), w * 0.055f, (w - bw) / 2, bw)
    }

    override fun onTouchEvent(event: MotionEvent?) = true
}
