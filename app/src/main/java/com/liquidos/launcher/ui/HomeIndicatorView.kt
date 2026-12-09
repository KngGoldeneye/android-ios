package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.liquidos.launcher.core.GlassEngine

/** The iOS home indicator pill. Gestures are handled by [GestureRootLayout]; this only draws. */
class HomeIndicatorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var pillWidth = dp(134f * 0.6f)
    var pillHeight = dp(5f * 0.6f)
    var bottomGap = dp(5f)
    var forceDark: Boolean? = null
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val dark = forceDark ?: (GlassEngine.luminance > 0.72f)
        p.color = if (dark) 0xE6000000.toInt() else 0xF2FFFFFF.toInt()
        val cx = width / 2f
        val bottom = height - bottomGap
        c.drawRoundRect(cx - pillWidth / 2, bottom - pillHeight, cx + pillWidth / 2, bottom, pillHeight / 2, pillHeight / 2, p)
    }
}
