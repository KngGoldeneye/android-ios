package com.liquidos.launcher

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.IosSlider
import com.liquidos.launcher.ui.dpi

/** Settings pages added after the first release, kept out of IosSettingsActivity so that file stays readable. */

/** A titled slider row (value 0..1 mapped onto [lo]..[hi]). */
internal fun LinearLayout.settingsSlider(title: String, get: () -> Float, set: (Float) -> Unit, lo: Float, hi: Float) {
    val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(10f), dpi(16f), dpi(10f)) }
    box.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(0xFF000000.toInt()) })
    box.addView(IosSlider(context).apply { value = ((get() - lo) / (hi - lo)).coerceIn(0f, 1f); onChange = { v -> set(lo + v * (hi - lo)) } })
    addView(box)
}

internal fun IosSettingsActivity.buildAccessibility(): View = scrollPage {
    section("Display", "Reduce Transparency swaps the blurred glass for solid materials. Increase Contrast adds definite edges and a stronger tint to every panel.") {
        switchRow("Reduce Transparency", Glyphs.G.DROP, 0xFF007AFF.toInt(), Prefs.reduceTransparency) { Prefs.reduceTransparency = it; com.liquidos.launcher.core.GlassEngine.notifyChanged() }
        switchRow("Increase Contrast", Glyphs.G.HALF, 0xFF007AFF.toInt(), Prefs.increaseContrast) { Prefs.increaseContrast = it; com.liquidos.launcher.core.GlassEngine.notifyChanged() }
    }
    section("Motion", "Reduce Motion removes bounce from every spring, turns off wallpaper parallax and shortens transitions.") {
        switchRow("Reduce Motion", Glyphs.G.HAND, 0xFF007AFF.toInt(), Prefs.reduceMotion) { Prefs.reduceMotion = it }
    }
    section {
        row("More Accessibility Settings", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
    }
}

/** Parallax / dim / blur options on the Wallpaper page. */
internal fun IosSettingsActivity.wallpaperBehaviour(col: LinearLayout) {
    col.section("Behaviour", "Parallax moves the wallpaper slightly as you tilt the phone. Dimming and blur apply to the Home Screen and Lock Screen.") {
        switchRow("Parallax", null, 0, Prefs.parallax) { Prefs.parallax = it }
        switchRow("Blur Home Screen", null, 0, Prefs.homeBlur) { Prefs.homeBlur = it }
        settingsSlider("Dim Home Screen", { Prefs.homeDim }, { Prefs.homeDim = it }, 0f, 0.6f)
        settingsSlider("Dim Lock Screen", { Prefs.lockDim }, { Prefs.lockDim = it }, 0f, 0.6f)
    }
}
