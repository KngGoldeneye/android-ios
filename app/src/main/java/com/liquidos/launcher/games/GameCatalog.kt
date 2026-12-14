package com.liquidos.launcher.games

import org.json.JSONObject

/** One game from games.json (see the liquid-games repo). */
class Game(
    val id: String, val title: String, val subtitle: String, val description: String, val icon: String,
    val color1: Int, val color2: Int, val entry: String, val category: String,
    val minPlayers: Int, val maxPlayers: Int, val modes: List<String>, val net: Boolean,
    val builtin: Boolean, val pack: String, val size: Long, val sha256: String, val featured: Boolean,
    val largeFile: String = "", val isLarge: Boolean = false
) {
    val playersText: String get() = when {
        minPlayers == maxPlayers && maxPlayers == 1 -> "Solo"
        minPlayers == maxPlayers -> "$maxPlayers players"
        else -> "$minPlayers–$maxPlayers players"
    }
    val modesText: String get() = modes.joinToString(" · ") { when (it) { "solo" -> "Offline"; "local" -> "On this phone"; else -> "Online" } }
    val meta: String get() = "$playersText · $modesText"
}

/**
 * Reads games.json, the bundled one and the one published at baseUrl, and merges them. No Android classes, so it is unit-tested.
 *
 * The published catalog is not trusted more than it has to be: it can add or update downloadable games (packs and large files) only. Built-in games always come
 * from the APK (their files are in it), and baseUrl always comes from the APK, so a changed catalog can't redirect downloads somewhere else.
 * Every entry is validated like a bundled one, plus a download needs a real size and a 64-digit sha256.
 */
object GameCatalog {
    const val MAX_CATALOG_BYTES = 256 * 1024
    private val HEX64 = Regex("[0-9a-fA-F]{64}")
    private val COLOR = Regex("#[0-9a-fA-F]{6}")

    class Catalog(val baseUrl: String, val games: List<Game>, val relay: String = "")

    /** A room-server address: wss:// (or ws:// for your own network), no spaces or quotes. */
    fun validRelay(s: String) = (s.startsWith("wss://") || s.startsWith("ws://")) && s.length in 8..200 && s.none { it.isWhitespace() || it == '"' || it == '\'' || it == '<' }

    private fun color(s: String, def: Int): Int = if (COLOR.matches(s)) (0xFF000000L or s.substring(1).toLong(16)).toInt() else def

    private fun parseGame(o: JSONObject): Game? {
        val id = o.optString("id"); val entry = o.optString("entry")
        if (!PackInstaller.isValidId(id) || entry.isEmpty() || entry.startsWith("/") || entry.contains("..") || entry.contains(":") || !entry.startsWith("$id/")) return null
        val kind = o.optString("kind")
        if (kind != "pack" && kind != "builtin" && kind != "large") return null
        val pl = o.optJSONObject("players")
        val modes = o.optJSONArray("modes")?.let { m -> (0 until m.length()).map { m.optString(it) } }?.filter { it == "solo" || it == "local" || it == "online" }?.takeIf { it.isNotEmpty() } ?: listOf("solo")
        val min = (pl?.optInt("min", 1) ?: 1).coerceIn(1, 4); val max = (pl?.optInt("max", 1) ?: 1).coerceIn(min, 4)
        val builtin = kind == "builtin"
        val isLarge = kind == "large"
        val pack = o.optString("pack")
        val largeFile = o.optString("large")
        val size = o.optLong("size")
        val sha = o.optString("sha256")

        if (kind == "pack" &&
            (pack != "packs/$id.zip" || size <= 0 ||
             size > PackInstaller.MAX_PACK_BYTES || !HEX64.matches(sha))) return null

        if (isLarge &&
            (largeFile != "large/$id.html" || size <= 0 ||
             size > 100L * 1024L * 1024L || !HEX64.matches(sha))) return null

        return Game(id, o.optString("title", id).take(60), o.optString("subtitle").take(120), o.optString("description").take(500), o.optString("icon", "🎮").take(8),
            color(o.optString("color1"), 0xFF5E5CE6.toInt()), color(o.optString("color2"), 0xFF3634A3.toInt()), entry, o.optString("category", "Arcade").take(20),
            min, max, modes, o.optBoolean("net"), builtin, pack, size, sha.lowercase(), o.optBoolean("featured"),
            largeFile, isLarge)
    }

    fun parse(json: String): Catalog? = try {
        val o = JSONObject(json)
        if (o.optInt("version") != 2) null else {
            val base = o.optString("baseUrl").takeIf { it.startsWith("https://") && it.endsWith("/") && it.length < 200 && it.none { c -> c.isWhitespace() || c == '"' || c == '\'' } } ?: ""
            val a = o.getJSONArray("games")
            val games = (0 until a.length()).mapNotNull { parseGame(a.getJSONObject(it)) }.distinctBy { it.id }
            Catalog(base, games, o.optString("relay").takeIf { validRelay(it) } ?: "")
        }
    } catch (_: Exception) { null }

    /** [bundled] is what the APK carries; [remote] is the published catalog (or null). Returns the games to show. */
    fun merge(bundled: Catalog, remote: Catalog?): List<Game> {
        if (remote == null) return bundled.games
        val builtins = bundled.games.filter { it.builtin }
        val builtinIds = builtins.map { it.id }.toSet()
        val packs = remote.games.filter { !it.builtin && it.id !in builtinIds }
        return builtins + packs
    }
}
