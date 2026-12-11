package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.liquidos.launcher.core.MedicalId

/**
 * The iOS "Emergency" screen reachable from the locked Lock Screen / passcode pad: a call button for the local
 * emergency number (opens the dialer with the number filled in, so nothing is dialled by accident) and the Medical ID card.
 */
class EmergencyView(context: Context, private val onDial: (String) -> Unit, private val onClose: () -> Unit) : FrameLayout(context) {

    init {
        isClickable = true
        addView(WallpaperView(context).apply { blurred = true; dim = 0.55f }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dpi(22f), dpi(54f), dpi(22f), dpi(30f)) }
        col.addView(TextView(context).apply {
            text = "Emergency"; setTextColor(0xFFFFFFFF.toInt()); textSize = 22f; typeface = Fonts.bold; gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))
        val num = MedicalId.emergencyNumber()
        col.addView(button("Call $num", 0xFFFF3B30.toInt()) { onDial(num) }, LinearLayout.LayoutParams(-1, dpi(54f)).apply { topMargin = dpi(18f) })
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(12f), dpi(16f), dpi(12f))
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dpi(18f).toFloat() }
        }
        card.addView(TextView(context).apply { text = "Medical ID"; setTextColor(0xFFFF453A.toInt()); textSize = 13f; typeface = Fonts.bold })
        if (MedicalId.isEmpty) {
            card.addView(TextView(context).apply {
                text = "No Medical ID yet. Add one in Settings → Medical ID so first responders can see it from here."
                setTextColor(0xCCFFFFFF.toInt()); textSize = 13f; setPadding(0, dpi(6f), 0, 0)
            })
        } else for ((key, label) in MedicalId.fields) {
            val v = MedicalId.get(key); if (v.isEmpty()) continue
            card.addView(TextView(context).apply { text = label; setTextColor(0x99FFFFFF.toInt()); textSize = 11f; setPadding(0, dpi(8f), 0, 0) })
            card.addView(TextView(context).apply { text = v; setTextColor(0xFFFFFFFF.toInt()); textSize = 15f })
        }
        val sv = ScrollView(context).apply { overScrollMode = View.OVER_SCROLL_NEVER; addView(card) }
        col.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dpi(16f) })
        val phone = MedicalId.get("phone")
        if (phone.isNotEmpty()) col.addView(button("Call ${MedicalId.get("contact").ifEmpty { "Emergency Contact" }}", 0x55FFFFFF) { onDial(phone) },
            LinearLayout.LayoutParams(-1, dpi(46f)).apply { topMargin = dpi(12f) })
        col.addView(button("Cancel", 0x33FFFFFF) { onClose() }, LinearLayout.LayoutParams(-1, dpi(46f)).apply { topMargin = dpi(10f) })
        addView(col, LayoutParams(-1, -1))
    }

    private fun button(text: String, fill: Int, run: () -> Unit) = TextView(context).apply {
        this.text = text; setTextColor(0xFFFFFFFF.toInt()); textSize = 16f; typeface = Fonts.bold; gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(fill); cornerRadius = 1000f }
        isClickable = true; setOnClickListener { Haptics.tick(this); run() }
    }
}
