package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidos.launcher.core.Prefs

/**
 * iOS passcode pad (4 digits) for the Digital-Detox app hider.
 * mode VERIFY → onSuccess when the stored PIN matches; mode SET → enter twice, then stores it.
 */
class PinPadView(context: Context, private val mode: Mode, private val onDone: (Boolean) -> Unit) : FrameLayout(context) {
    enum class Mode { VERIFY, SET }

    private val title = TextView(context)
    private val dots = object : View(context) {
        override fun onDraw(c: Canvas) {
            val r = height * 0.32f; val gap = r * 3.2f
            var x = width / 2f - gap * 1.5f
            for (i in 0 until 4) {
                p.style = if (i < entry.length) Paint.Style.FILL else Paint.Style.STROKE
                p.strokeWidth = dp(1.2f); p.color = 0xFFFFFFFF.toInt()
                c.drawCircle(x, height / 2f, r, p); x += gap
            }
        }
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var entry = ""
    private var first: String? = null

    init {
        isClickable = true
        addView(WallpaperView(context).apply { blurred = true; dim = 0.45f }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        title.setTextColor(0xFFFFFFFF.toInt()); title.textSize = 15f; title.gravity = Gravity.CENTER
        title.text = if (mode == Mode.SET) "Create a Passcode" else "Enter Passcode"
        col.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        col.addView(dots, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(14f)).apply { topMargin = dpi(14f); bottomMargin = dpi(18f) })
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
        val size = dpi(56f)
        for (r in 0 until 4) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (c in 0 until 3) {
                val k = keys[r * 3 + c]
                val key: View = if (k.isEmpty()) (if (Prefs.emergencyButton) TextView(context).apply {
                    text = "Emergency"; setTextColor(0xFFFFFFFF.toInt()); textSize = 12f; gravity = Gravity.CENTER
                    setOnClickListener { showEmergency() }
                } else View(context)) else if (k == "⌫") TextView(context).apply {
                    text = "Delete"; setTextColor(0xFFFFFFFF.toInt()); textSize = 13f; gravity = Gravity.CENTER
                    setOnClickListener { if (entry.isNotEmpty()) { entry = entry.dropLast(1); dots.invalidate() } else onDone(false) }
                } else KeyView(context, k)
                row.addView(key, LinearLayout.LayoutParams(size, size).apply { setMargins(dpi(9f), dpi(5f), dpi(9f), dpi(5f)) })
            }
            col.addView(row)
        }
        addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private fun showEmergency() {
        lateinit var v: EmergencyView
        v = EmergencyView(context, { n ->
            try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + n)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }, { removeView(v) })
        addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun press(d: String) {
        if (entry.length >= 4) return
        entry += d; dots.invalidate()
        if (entry.length == 4) postDelayed({ complete() }, 120)
    }

    private fun complete() {
        when (mode) {
            Mode.VERIFY -> if (Prefs.checkPin(entry)) onDone(true) else shake()
            Mode.SET -> if (first == null) { first = entry; entry = ""; title.text = "Confirm Passcode"; dots.invalidate() }
                else if (first == entry) { Prefs.setPin(entry); onDone(true) }
                else { first = null; title.text = "Passcodes didn't match. Try again."; shake() }
        }
    }

    private fun shake() {
        Haptics.error(this)
        entry = ""; dots.invalidate()
        dots.animate().translationX(dp(14f)).setDuration(50).withEndAction {
            dots.animate().translationX(-dp(14f)).setDuration(80).withEndAction { dots.animate().translationX(0f).setDuration(60).start() }.start()
        }.start()
    }

    private inner class KeyView(ctx: Context, val digit: String) : LiquidGlassView(ctx) {
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.light }
        init { circle = true; isClickable = true; setOnClickListener { Haptics.tick(this); press(digit) } }
        override fun setPressed(pressed: Boolean) { super.setPressed(pressed); highlight = if (pressed) 0.8f else 0f }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            tp.textSize = height * 0.42f
            val fm = tp.fontMetrics
            canvas.drawText(digit, width / 2f, height / 2f - (fm.ascent + fm.descent) / 2, tp)
        }
    }

    override fun onTouchEvent(event: MotionEvent?) = true
}
