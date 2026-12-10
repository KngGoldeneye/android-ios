package com.liquidos.launcher.ui.widgets

import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.core.WidgetType

/** What "Edit Widget" offers for each widget type. Values are stored in [WidgetItem.options]. */
object WidgetConfig {
    class Opt(val key: String, val title: String, val values: List<Pair<String, String>>, val def: String) {
        fun label(v: String?) = values.firstOrNull { it.first == (v ?: def) }?.second ?: values.first().second
        fun next(v: String?): String {
            val i = values.indexOfFirst { it.first == (v ?: def) }
            return values[(i + 1) % values.size].first
        }
    }

    private val onOff = listOf("on" to "On", "off" to "Off")

    fun schema(t: WidgetType): List<Opt> = when (t) {
        WidgetType.CLOCK -> listOf(
            Opt("face", "Face", listOf("light" to "Light", "dark" to "Dark"), "light"),
            Opt("seconds", "Seconds Hand", onOff, "on"))
        WidgetType.WEATHER -> listOf(Opt("unit", "Temperature", listOf("c" to "Celsius", "f" to "Fahrenheit"), "c"))
        WidgetType.CALENDAR -> listOf(Opt("accent", "Accent", listOf("red" to "Red", "orange" to "Orange", "blue" to "Blue", "green" to "Green", "purple" to "Purple"), "red"))
        WidgetType.STACK -> listOf(
            Opt("smart", "Smart Rotate", onOff, "on"),
            Opt("weather", "Weather", onOff, "on"), Opt("calendar", "Calendar", onOff, "on"),
            Opt("battery", "Batteries", onOff, "on"), Opt("clock", "Clock", onOff, "on"))
        WidgetType.ACTIVITY -> listOf(Opt("goal", "Step Goal", listOf("5000" to "5,000", "8000" to "8,000", "10000" to "10,000", "12000" to "12,000"), "8000"))
        WidgetType.CALENDAR_MONTH -> listOf(Opt("accent", "Accent", listOf("red" to "Red", "orange" to "Orange", "blue" to "Blue", "green" to "Green", "purple" to "Purple"), "red"))
        else -> emptyList()
    }

    /** Free-text option edited through an alert: (option key, sheet label, alert title, hint) for the widgets that have one. */
    fun textOption(t: WidgetType): List<TextOpt> = when (t) {
        WidgetType.NOTES, WidgetType.NOTES_WIDE -> listOf(TextOpt("text", "Edit Note…", "Note", null))
        WidgetType.STOCKS, WidgetType.STOCKS_WIDE -> listOf(TextOpt("symbols", "Edit Symbols…", "Symbols", "Comma separated, e.g. aapl, msft, tsla"))
        WidgetType.REMINDERS, WidgetType.REMINDERS_WIDE -> listOf(TextOpt("items", "Clear Completed", "", null))
        else -> emptyList()
    }
    class TextOpt(val key: String, val label: String, val title: String, val hint: String?)

    fun get(opts: Map<String, String>, key: String): String? = opts[key]

    fun accentColor(name: String?) = when (name) {
        "orange" -> 0xFFFF9F0A.toInt(); "blue" -> 0xFF0A84FF.toInt(); "green" -> 0xFF30D158.toInt(); "purple" -> 0xFFBF5AF2.toInt()
        else -> 0xFFFF453A.toInt()
    }

    /** Next value for [opt] on [item]; refuses to switch off the last Smart Stack widget. Returns false if refused. */
    fun cycle(item: WidgetItem, opt: Opt): Boolean {
        val nv = opt.next(item.options[opt.key])
        if (item.type == WidgetType.STACK && opt.key in listOf("weather", "calendar", "battery", "clock") && nv == "off") {
            val left = listOf("weather", "calendar", "battery", "clock").count { it != opt.key && item.options[it] != "off" }
            if (left == 0) return false
        }
        if (nv == opt.def) item.options.remove(opt.key) else item.options[opt.key] = nv
        return true
    }
}
