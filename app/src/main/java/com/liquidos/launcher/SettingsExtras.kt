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

// ---------------------------------------------------------------------------------------------- Focus

internal fun IosSettingsActivity.buildFocusList(): View = scrollPage {
    section(footer = "A Focus hides notifications from apps you haven't allowed, shows a pill on the Lock Screen and, with Do Not Disturb access, also silences Android itself. Schedules turn a Focus on and off by themselves.") {
        for (f in com.liquidos.launcher.core.FocusManager.list) {
            val status = when {
                com.liquidos.launcher.core.FocusManager.activeId == f.id -> "On"
                f.schedule.enabled -> com.liquidos.launcher.core.FocusManager.format(f.schedule.startMin) + "–" + com.liquidos.launcher.core.FocusManager.format(f.schedule.endMin)
                else -> "Off"
            }
            row(f.name, com.liquidos.launcher.ui.focusGlyph(f.glyph), f.color, value = status, onClick = { push(f.name, buildFocusDetail(f)) })
        }
    }
    section(footer = "Allows the launcher to switch Android's Do Not Disturb together with a Focus. Without it, Focus only filters inside the launcher.") {
        row("Do Not Disturb Access", Glyphs.G.BELL, 0xFFFF3B30.toInt(),
            value = if (com.liquidos.launcher.core.FocusManager.hasPolicyAccess()) "On" else "Off",
            onClick = { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) })
    }
}

internal fun IosSettingsActivity.buildFocusDetail(f: com.liquidos.launcher.core.FocusManager.Focus): View = scrollPage {
    val fm = com.liquidos.launcher.core.FocusManager
    section {
        switchRow("On", com.liquidos.launcher.ui.focusGlyph(f.glyph), f.color, fm.activeId == f.id) { on -> fm.set(if (on) f.id else null) }
    }
    section("Allowed Notifications", "Apps you allow can still show notifications on the Lock Screen while this Focus is on.") {
        row("Apps", Glyphs.G.GRID, 0xFF5E5CE6.toInt(), value = if (f.allowed.isEmpty()) "None" else f.allowed.size.toString(),
            onClick = { push("Allowed Apps", buildFocusApps(f)) })
    }
    section("Schedule", "The Focus turns on at the start time and off at the end time on the chosen days. Checked once a minute while the launcher is running.") {
        switchRow("Schedule", Glyphs.G.ALARM, 0xFFFF9F0A.toInt(), f.schedule.enabled) { f.schedule.enabled = it; fm.save() }
        val startV = row("Starts", value = fm.format(f.schedule.startMin), chevron = false, onClick = null)
        val endV = row("Ends", value = fm.format(f.schedule.endMin), chevron = false, onClick = null)
        fun pick(isStart: Boolean, v: TextView) {
            val cur = if (isStart) f.schedule.startMin else f.schedule.endMin
            android.app.TimePickerDialog(this@buildFocusDetail, { _, h, m ->
                if (isStart) f.schedule.startMin = h * 60 + m else f.schedule.endMin = h * 60 + m
                v.text = fm.format(h * 60 + m); fm.save()
            }, cur / 60, cur % 60, true).show()
        }
        (startV.parent as View).setOnClickListener { pick(true, startV) }
        (endV.parent as View).setOnClickListener { pick(false, endV) }
        val daysV = row("Repeat", value = daysName(f.schedule.days), chevron = false, onClick = null)
        (daysV.parent as View).setOnClickListener {
            f.schedule.days = when (f.schedule.days) { fm.ALL_DAYS -> fm.WEEKDAYS; fm.WEEKDAYS -> fm.WEEKENDS; else -> fm.ALL_DAYS }
            daysV.text = daysName(f.schedule.days); fm.save()
        }
    }
    section("Colour") {
        addView(swatchRow(intArrayOf(0xFF5E5CE6.toInt(), 0xFF30B0C7.toInt(), 0xFFBF5AF2.toInt(), 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt()),
            { f.color }) { f.color = it; fm.save() })
    }
}

private fun daysName(d: Int) = when (d) {
    com.liquidos.launcher.core.FocusManager.WEEKDAYS -> "Weekdays"
    com.liquidos.launcher.core.FocusManager.WEEKENDS -> "Weekends"
    else -> "Every Day"
}

internal fun IosSettingsActivity.buildFocusApps(f: com.liquidos.launcher.core.FocusManager.Focus): View = scrollPage {
    section {
        for (app in com.liquidos.launcher.core.AppRepository.visibleApps()) {
            val sw = com.liquidos.launcher.ui.IosSwitch(context).apply {
                setCheckedImmediate(app.packageName in f.allowed)
                onChange = { on -> if (on) f.allowed.add(app.packageName) else f.allowed.remove(app.packageName); com.liquidos.launcher.core.FocusManager.save() }
            }
            row(app.label, bitmap = app.icon, chevron = false, accessory = sw)
        }
    }
}

// ---------------------------------------------------------------------------------------------- StandBy

internal fun IosSettingsActivity.buildStandBy(): View = scrollPage {
    section(footer = "While charging, turn the phone on its side to show a big clock. In a dark room, Night Mode turns it red so it doesn't light up the room. Needs the launcher to be running.") {
        switchRow("StandBy", Glyphs.G.ISLAND, 0xFF1C1C1E.toInt(), Prefs.standBy) { Prefs.standBy = it }
        switchRow("Night Mode", Glyphs.G.MOON, 0xFFFF3B30.toInt(), Prefs.standByNight) { Prefs.standByNight = it }
    }
    val all = ArrayList<View>()
    section("Style") {
        listOf("Digital", "Analog", "Large Numerals").forEachIndexed { i, n ->
            row(n, accessory = checkAccessory { Prefs.standByStyle == i }.also { all.add(it) }, chevron = false, onClick = { Prefs.standByStyle = i; all.forEach { v -> v.invalidate() } })
        }
    }
}
