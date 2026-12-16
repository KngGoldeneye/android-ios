package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.liquidos.launcher.games.EaglerExitFlow.Text

/**
 * The two dialogs of the interim "leave Eaglercraft" flow (see [com.liquidos.launcher.games.EaglerExitFlow]), in the same dark iOS-style card as
 * [GameAlert]. They differ from it where the job needs it: the body scrolls (five steps and a warning do not fit a landscape phone otherwise),
 * the card never grows past the screen, and every button is at least 52 dp tall so it is easy to hit with a thumb.
 *
 * Like [GameAlert] the caller adds the returned layer on top of the game and removes it when a callback runs. The layer swallows touches so
 * nothing reaches the game underneath, and it never touches the game's WebView.
 */
object EaglerExitDialog {
    /** First dialog: how to leave safely. [onReturn] dismisses it, [onAtTitle] goes on to the confirmation. */
    fun guide(ctx: Context, u: Float, onReturn: () -> Unit, onAtTitle: () -> Unit): FrameLayout {
        val steps = Text.GUIDE_STEPS.mapIndexed { i, s -> "${i + 1}.  $s" }.joinToString("\n")
        return build(ctx, u, Text.GUIDE_TITLE,
            listOf(Para(Text.GUIDE_INTRO, bold = true), Para(steps, left = true), Para(Text.GUIDE_LIMIT, dim = true)),
            Btn(Text.GUIDE_RETURN, bold = false, color = BLUE, click = onReturn),
            Btn(Text.GUIDE_AT_TITLE, bold = true, color = BLUE, click = onAtTitle))
    }

    /** Second dialog: the last word. [onKeep] returns to the game, [onExit] is the only action that closes it. */
    fun confirm(ctx: Context, u: Float, onKeep: () -> Unit, onExit: () -> Unit): FrameLayout =
        build(ctx, u, Text.CONFIRM_TITLE, listOf(Para(Text.CONFIRM_MESSAGE)),
            Btn(Text.CONFIRM_KEEP, bold = true, color = BLUE, click = onKeep),
            Btn(Text.CONFIRM_EXIT, bold = false, color = RED, click = onExit))

    private class Para(val text: String, val bold: Boolean = false, val left: Boolean = false, val dim: Boolean = false)
    private class Btn(val label: String, val bold: Boolean, val color: Int, val click: () -> Unit)

    private const val BLUE = 0xFF0A84FF.toInt()
    private const val RED = 0xFFFF453A.toInt()
    private const val HAIRLINE = 0x33FFFFFF

    /** A ScrollView that never grows past [max] pixels, so the buttons under it always stay on screen. */
    private class MaxHeightScroll(ctx: Context, private val max: Int) : ScrollView(ctx) {
        override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST)) }
    }

    private fun build(ctx: Context, u: Float, title: String, body: List<Para>, left: Btn, right: Btn): FrameLayout {
        val dm = ctx.resources.displayMetrics
        fun px(v: Float) = (v * u + 0.5f).toInt()
        fun dp(v: Float) = (v * dm.density + 0.5f).toInt()
        // text is never smaller than 14 sp, whatever the screen scale of the rest of the app
        fun size(units: Float, minSp: Float) = maxOf(units * u, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, minSp, dm))
        fun tv(t: String, units: Float, minSp: Float, color: Int, face: Typeface) = TextView(ctx).apply {
            text = t; setTextSize(TypedValue.COMPLEX_UNIT_PX, size(units, minSp)); setTextColor(color); typeface = face; includeFontPadding = false
        }

        val layer = FrameLayout(ctx).apply {
            setBackgroundColor(0x99000000.toInt()); isClickable = true; isFocusable = true
            accessibilityPaneTitle = title          // API 28: TalkBack announces the dialog when it appears
        }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xF52C2C2E.toInt()); cornerRadius = 22f * u }
        }
        card.addView(tv(title, 18f, 18f, 0xFFFFFFFF.toInt(), Fonts.bold).apply { gravity = Gravity.CENTER; setPadding(px(20f), px(20f), px(20f), px(10f)) })

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), 0, px(20f), px(14f)) }
        for (p in body) {
            col.addView(tv(p.text, 14f, 14f, if (p.dim) 0x99FFFFFF.toInt() else 0xE6FFFFFF.toInt(), if (p.bold) Fonts.bold else Fonts.regular).apply {
                gravity = if (p.left) Gravity.START else Gravity.CENTER; setLineSpacing(0f, 1.15f)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) })
        }
        // at most half of the short side: title and buttons keep the rest, in either landscape direction
        card.addView(MaxHeightScroll(ctx, minOf(dm.heightPixels, dm.widthPixels) / 2).apply {
            overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; addView(col)
        })

        card.addView(View(ctx).apply { setBackgroundColor(HAIRLINE) }, LinearLayout.LayoutParams(-1, 1))
        val buttons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(b: Btn) = tv(b.label, 17f, 16f, b.color, if (b.bold) Fonts.bold else Fonts.regular).apply {
            gravity = Gravity.CENTER; setPadding(px(8f), px(10f), px(8f), px(10f)); minHeight = dp(52f)
            isClickable = true; isFocusable = true
            setOnClickListener { Haptics.tick(this); b.click() }
        }
        buttons.addView(button(left), LinearLayout.LayoutParams(0, -2, 1f))
        buttons.addView(View(ctx).apply { setBackgroundColor(HAIRLINE) }, LinearLayout.LayoutParams(1, -1))
        buttons.addView(button(right), LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(buttons)

        // wide enough for the text, never wider than the screen; the caller pads the layer by the cutout so the card stays clear of it
        layer.addView(card, FrameLayout.LayoutParams(minOf(px(460f), (dm.widthPixels * 0.9f).toInt()), -2, Gravity.CENTER))
        return layer
    }
}
