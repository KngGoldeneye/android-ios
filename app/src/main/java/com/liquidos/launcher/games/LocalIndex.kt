package com.liquidos.launcher.games

import org.json.JSONArray
import org.json.JSONObject

/** The list of imported games (id, title, size, heavy flag, import time, "don't warn again") kept as a small JSON file. Plain Kotlin, unit-tested. */
object LocalIndex {
    class Item(val id: String, val title: String, val size: Long, val heavy: Boolean, val at: Long, val warnOff: Boolean = false)

    fun parse(text: String): List<Item> {
        val out = ArrayList<Item>()
        try {
            val a = JSONArray(text)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (!LocalGameImporter.isLocalId(id) || out.any { it.id == id }) continue
                out.add(Item(id, LocalGameImporter.cleanTitle(o.optString("title"), "Imported game"), o.optLong("size").coerceAtLeast(0), o.optBoolean("heavy"), o.optLong("at"), o.optBoolean("warnOff")))
            }
        } catch (_: Exception) { return emptyList() }
        return out
    }

    fun toJson(items: List<Item>): String {
        val a = JSONArray()
        for (it in items) a.put(JSONObject().put("id", it.id).put("title", it.title).put("size", it.size).put("heavy", it.heavy).put("at", it.at).put("warnOff", it.warnOff))
        return a.toString()
    }

    /** How the Games app shows an imported game (it reuses the same rows, detail sheet and player as catalog games). */
    fun toGame(it: Item) = Game(
        it.id, it.title, "Imported · " + PackInstaller.format(it.size), "Imported from this phone. It runs offline in a locked-down page: no internet.", "📄",
        0xFF5E5CE6.toInt(), 0xFF1E1B4B.toInt(), "${it.id}/index.html", "Imported", 1, 1, listOf("solo"), false, false, "", it.size, "", false)
}
