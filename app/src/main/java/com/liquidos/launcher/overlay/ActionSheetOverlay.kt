package com.liquidos.launcher.overlay

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi

/** iOS action sheet in Liquid Glass (remove app / delete app / add widget …). */
class ActionSheetOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {
    data class Action(val label: String, val destructive: Boolean = false, val run: () -> Unit)

    override val dismissDirection = Dismiss.DOWN
    override val dismissDistance: Float get() = dp(240f)
    override val zLevel = 4

    private val scrim = View(context).apply { setBackgroundColor(0x66000000) }
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val group = LiquidGlassView(context).apply { glassStyle = LiquidGlassView.STYLE_CHROME; cornerRadius = dp(16f) }
    private val groupList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    /** Long lists (the widget gallery) scroll inside the sheet instead of running off the screen. */
    private val scroll = object : android.widget.ScrollView(context) {
        override fun onMeasure(w: Int, h: Int) {
            val cap = (this@ActionSheetOverlay.height * 0.62f).toInt().coerceAtLeast(dpi(220f))
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
        }
    }.apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
    private val cancel = LiquidGlassView(context).apply { glassStyle = LiquidGlassView.STYLE_CHROME; cornerRadius = dp(16f) }

    init {
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val m = dpi(8f)
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(m, 0, m, m) })
        scroll.addView(groupList)
        group.addView(scroll)
        column.addView(group)
        val cancelLabel = row("Cancel", false, bold = true) { close() }
        cancel.addView(cancelLabel)
        column.addView(cancel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = m })
    }

    /** iOS-style Share sheet: every app that accepts text, as a scrolling list of actions. */
    fun share(text: String, title: String = "Share") {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
        val pm = context.packageManager
        val acts = pm.queryIntentActivities(send, 0).filter { it.activityInfo.packageName != context.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
            .map { ri ->
                Action(ri.loadLabel(pm).toString()) {
                    host.startIntentSafely(android.content.Intent(send).setClassName(ri.activityInfo.packageName, ri.activityInfo.name))
                }
            }
        if (acts.isEmpty()) show(title, listOf(Action("No apps can share this") {})) else show(title, acts)
    }

    fun show(title: String?, actions: List<Action>) {
        groupList.removeAllViews()
        if (!title.isNullOrEmpty()) {
            val t = TextView(context)
            t.text = title; t.textSize = 11f; t.setTextColor(0xFF8A8A8E.toInt()); t.gravity = Gravity.CENTER
            t.setPadding(dpi(14f), dpi(10f), dpi(14f), dpi(10f))
            groupList.addView(t)
            groupList.addView(divider())
        }
        actions.forEachIndexed { i, a ->
            groupList.addView(row(a.label, a.destructive) { close(); a.run() })
            if (i < actions.lastIndex) groupList.addView(divider())
        }
        open()
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(0x33000000)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, dpi(0.5f)))
    }

    private fun row(label: String, destructive: Boolean, bold: Boolean = false, click: () -> Unit) = TextView(context).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        typeface = if (bold) Fonts.medium else Fonts.regular
        setTextColor(if (destructive) 0xFFFF3B30.toInt() else 0xFF0A84FF.toInt())
        minHeight = dpi(44f)
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        scrim.alpha = c
        column.translationY = (1f - p) * (column.height + dpi(16f)).coerceAtLeast(dpi(200f))
    }

    override fun canStartDismiss(x: Float, y: Float) = !(scroll.canScrollVertically(1) || scroll.canScrollVertically(-1))

    override fun onBackgroundTap(x: Float, y: Float) = close()
}
