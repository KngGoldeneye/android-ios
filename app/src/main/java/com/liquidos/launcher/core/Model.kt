package com.liquidos.launcher.core

import android.content.ComponentName
import android.graphics.Bitmap
import android.os.UserHandle
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class AppCategory(val title: String) {
    SUGGESTIONS("Suggestions"),
    RECENT("Recently Added"),
    SOCIAL("Social"),
    UTILITIES("Utilities"),
    TOOLS("Tools"),
    ENTERTAINMENT("Entertainment"),
    GAMES("Games")
}

class AppInfo(
    val key: String,
    val component: ComponentName,
    val user: UserHandle,
    var label: String,
    var icon: Bitmap,
    val category: AppCategory,
    val installTime: Long,
    val isSystem: Boolean
) {
    val packageName: String get() = component.packageName
}

enum class WidgetType(val spanX: Int, val spanY: Int, val title: String, val subtitle: String) {
    DASHBOARD(4, 2, "Dashboard", "Time, weather, battery and up next — at a glance"),
    CLOCK(2, 2, "Clock", "Analog clock"),
    WEATHER(2, 2, "Weather", "Current conditions"),
    BATTERY(2, 2, "Batteries", "Battery ring"),
    CALENDAR(2, 2, "Calendar", "Today and up next"),
    STACK(2, 2, "Smart Stack", "Weather, Calendar, Batteries and Clock — swipe up or down"),
    NOTES(2, 2, "Notes", "A short note on your Home Screen"),
    NOTES_WIDE(4, 2, "Notes", "A wider note"),
    REMINDERS(2, 2, "Reminders", "A checklist you can tick off"),
    REMINDERS_WIDE(4, 2, "Reminders", "A wider checklist"),
    PHOTOS(2, 2, "Photos", "A recent picture from your gallery"),
    PHOTOS_WIDE(4, 2, "Photos", "A wide featured photo"),
    PHOTOS_LARGE(4, 4, "Photos", "A large featured photo"),
    ACTIVITY(2, 2, "Activity", "Steps, walking minutes and distance rings"),
    STOCKS(2, 2, "Stocks", "Delayed quotes for your symbols"),
    STOCKS_WIDE(4, 2, "Stocks", "Quotes in a wide card"),
    CALENDAR_MONTH(4, 4, "Calendar", "The whole month at a glance")
}

sealed class HomeItem {
    abstract val id: String
    open val spanX: Int get() = 1
    open val spanY: Int get() = 1
}

class AppItem(val key: String) : HomeItem() {
    override val id: String get() = key
}

class FolderItem(
    override val id: String = "folder:" + UUID.randomUUID().toString(),
    var name: String,
    val apps: MutableList<String>
) : HomeItem()

class WidgetItem(
    val type: WidgetType,
    override val id: String = "widget:" + type.name + ":" + UUID.randomUUID().toString()
) : HomeItem() {
    override val spanX: Int get() = type.spanX
    override val spanY: Int get() = type.spanY
    /** User choices from "Edit Widget" (key → value); a missing key means the option's default. */
    val options: MutableMap<String, String> = HashMap()
}

/** Pages + dock. Pure data; AppRepository owns the instance and persists it. */
class HomeModel(
    val pages: MutableList<MutableList<HomeItem>> = mutableListOf(mutableListOf()),
    val dock: MutableList<HomeItem> = mutableListOf()
) {
    fun allAppKeys(): Set<String> {
        val s = HashSet<String>()
        fun add(i: HomeItem) { when (i) { is AppItem -> s.add(i.key); is FolderItem -> s.addAll(i.apps); else -> {} } }
        pages.forEach { p -> p.forEach(::add) }
        dock.forEach(::add)
        return s
    }

    /** Finds the container list + index of an item id. */
    fun locate(id: String): Pair<MutableList<HomeItem>, Int>? {
        dock.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return dock to it }
        for (p in pages) p.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return p to it }
        return null
    }

    /** Reflow: push overflowing items to the next page; drop empty trailing pages. */
    fun normalize(cols: Int, rows: Int, keepEmptyPages: Boolean = false) {
        var i = 0
        while (i < pages.size) {
            val page = pages[i]
            val overflow = GridFlow.place(page, cols, rows).second
            if (overflow < page.size) {
                val moved = page.subList(overflow, page.size).toMutableList()
                page.subList(overflow, page.size).clear()
                if (i + 1 >= pages.size) pages.add(mutableListOf())
                pages[i + 1].addAll(0, moved)
            }
            i++
        }
        // remove empty pages (keep at least one)
        if (!keepEmptyPages) pages.removeAll { it.isEmpty() }
        if (pages.isEmpty()) pages.add(mutableListOf())
        while (dock.size > 4) {
            val extra = dock.removeAt(dock.lastIndex)
            pages.last().add(extra)
            normalize(cols, rows, keepEmptyPages)
        }
    }

    fun toJson(): String {
        fun item(i: HomeItem): JSONObject = JSONObject().apply {
            when (i) {
                is AppItem -> { put("t", "a"); put("k", i.key) }
                is FolderItem -> { put("t", "f"); put("id", i.id); put("n", i.name); put("apps", JSONArray(i.apps)) }
                is WidgetItem -> { put("t", "w"); put("id", i.id); put("w", i.type.name); if (i.options.isNotEmpty()) put("o", JSONObject(i.options as Map<*, *>)) }
            }
        }
        val o = JSONObject()
        o.put("pages", JSONArray().apply { pages.forEach { p -> put(JSONArray().apply { p.forEach { put(item(it)) } }) } })
        o.put("dock", JSONArray().apply { dock.forEach { put(item(it)) } })
        return o.toString()
    }

    companion object {
        fun fromJson(s: String): HomeModel? = try {
            val o = JSONObject(s)
            fun item(j: JSONObject): HomeItem? = when (j.optString("t")) {
                "a" -> AppItem(j.getString("k"))
                "f" -> {
                    val arr = j.getJSONArray("apps")
                    FolderItem(j.getString("id"), j.optString("n", "Folder"), MutableList(arr.length()) { arr.getString(it) })
                }
                "w" -> runCatching {
                    WidgetItem(WidgetType.valueOf(j.getString("w")), j.getString("id")).also { w ->
                        j.optJSONObject("o")?.let { o -> o.keys().forEach { k -> w.options[k] = o.optString(k) } }
                    }
                }.getOrNull()
                else -> null
            }
            val pagesArr = o.getJSONArray("pages")
            val pages = MutableList(pagesArr.length()) { pi ->
                val pa = pagesArr.getJSONArray(pi)
                (0 until pa.length()).mapNotNull { item(pa.getJSONObject(it)) }.toMutableList()
            }
            val da = o.getJSONArray("dock")
            HomeModel(pages, (0 until da.length()).mapNotNull { item(da.getJSONObject(it)) }.toMutableList())
        } catch (t: Throwable) { null }
    }
}

/** First-fit row-major placement shared by the model (pagination) and IconGridLayout (drawing). */
object GridFlow {
    class Cell(val item: HomeItem, val x: Int, val y: Int, val sx: Int, val sy: Int)

    /** @return placed cells, and the index of the first item that did not fit. */
    fun place(items: List<HomeItem>, cols: Int, rows: Int): Pair<List<Cell>, Int> {
        val occ = Array(rows) { BooleanArray(cols) }
        val out = ArrayList<Cell>(items.size)
        for ((index, item) in items.withIndex()) {
            val sx = item.spanX.coerceAtMost(cols)
            val sy = item.spanY.coerceAtMost(rows)
            var placed = false
            loop@ for (r in 0..rows - sy) for (c in 0..cols - sx) {
                var free = true
                check@ for (yy in r until r + sy) for (xx in c until c + sx) if (occ[yy][xx]) { free = false; break@check }
                if (free) {
                    for (yy in r until r + sy) for (xx in c until c + sx) occ[yy][xx] = true
                    out.add(Cell(item, c, r, sx, sy))
                    placed = true
                    break@loop
                }
            }
            if (!placed) return out to index
        }
        return out to items.size
    }
}
