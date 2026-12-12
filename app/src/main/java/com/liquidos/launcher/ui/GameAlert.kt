package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A small iOS-style alert for the Games app (dark card, centred title and message, hairline-separated buttons), with an optional text field
 * and an optional "don't ask again" tick. The caller adds the returned view on top of the page and removes it when [onDone] or [onCancel] runs.
 */
object GameAlert {
    fun build(ctx: Context, u: Float, title: String, message: String?, initialText: String?, checkLabel: String?, primary: String, destructive: Boolean, cancelLabel: String?,
              onDone: (text: String, checked: Boolean) -> Unit, onCancel: () -> Unit): FrameLayout {
        fun px(v: Float) = (v * u + 0.5f).toInt()
        fun tv(t: String, size: Float, color: Int, face: android.graphics.Typeface) = TextView(ctx).apply { text = t; setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u); setTextColor(color); typeface = face; includeFontPadding = false }
        val layer = FrameLayout(ctx).apply { setBackgroundColor(0x99000000.toInt()); isClickable = true }
        val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = GradientDrawable().apply { setColor(0xF52C2C2E.toInt()); cornerRadius = 22f * u } }
        card.addView(tv(title, 18f, 0xFFFFFFFF.toInt(), Fonts.bold).apply { gravity = Gravity.CENTER; setPadding(px(20f), px(20f), px(20f), px(6f)) })
        if (message != null) card.addView(tv(message, 14f, 0xCCFFFFFF.toInt(), Fonts.regular).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.12f); setPadding(px(20f), 0, px(20f), px(10f)) })
        var input: EditText? = null
        if (initialText != null) {
            input = EditText(ctx).apply {
                setText(initialText); setSelection(text.length); setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * u); setTextColor(0xFFFFFFFF.toInt()); typeface = Fonts.regular
                isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 10f * u }; setPadding(px(12f), px(10f), px(12f), px(10f))
            }
            card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(16f), px(4f), px(16f), px(14f)) })
        }
        var checked = false
        if (checkLabel != null) {
            val row = tv("\u2610  $checkLabel", 14f, 0xFFFFFFFF.toInt(), Fonts.regular).apply { setPadding(px(20f), px(4f), px(20f), px(14f)) }
            row.setOnClickListener { checked = !checked; row.text = (if (checked) "\u2611  " else "\u2610  ") + checkLabel; Haptics.tick(row) }
            card.addView(row)
        }
        card.addView(View(ctx).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(-1, 1))
        val buttons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, bold: Boolean, color: Int, click: () -> Unit) = tv(label, 17f, color, if (bold) Fonts.bold else Fonts.regular).apply {
            gravity = Gravity.CENTER; setPadding(px(6f), px(15f), px(6f), px(15f)); setOnClickListener { Haptics.tick(this); click() }
        }
        if (cancelLabel != null) {
            buttons.addView(button(cancelLabel, false, 0xFF0A84FF.toInt()) { onCancel() }, LinearLayout.LayoutParams(0, -2, 1f))
            buttons.addView(View(ctx).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(1, -1))
        }
        buttons.addView(button(primary, true, if (destructive) 0xFFFF453A.toInt() else 0xFF0A84FF.toInt()) { onDone(input?.text?.toString() ?: "", checked) }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(buttons)
        layer.addView(card, FrameLayout.LayoutParams(px(310f), -2, Gravity.CENTER))
        return layer
    }
}
