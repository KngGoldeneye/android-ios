package com.liquidos.launcher.games

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import com.liquidos.launcher.core.Background
import com.liquidos.launcher.core.Prefs
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** One game from games.json (see the liquid-games repo). */
class Game(
    val id: String, val title: String, val subtitle: String, val description: String, val icon: String,
    val color1: Int, val color2: Int, val entry: String, val category: String,
    val minPlayers: Int, val maxPlayers: Int, val modes: List<String>, val net: Boolean,
    val builtin: Boolean, val pack: String, val size: Long, val sha256: String, val featured: Boolean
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
 * The Games app's catalog and downloads.
 *
 * Built-in games live in the APK (assets/games). Downloadable games are zips ("packs"): fetched only when the user taps Get, from
 * baseUrl in games.json (https only) or, while baseUrl is empty, from the test copies bundled in assets/packs. Either way the
 * zip must match the size and sha256 in the catalog before [PackInstaller] unpacks it into files/games/<id>. Remove deletes the folder.
 */
object GameStore {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    var games: List<Game> = emptyList(); private set
    var baseUrl = ""; private set
    private val busy = ConcurrentHashMap<String, Int>()

    /** Where downloaded games are unpacked. */
    val dir: File get() = File(app.filesDir, "games")

    fun init(ctx: Context) {
        app = ctx.applicationContext
        try {
            val o = JSONObject(app.assets.open("games/games.json").bufferedReader().use { it.readText() })
            baseUrl = o.optString("baseUrl").takeIf { it.startsWith("https://") && it.endsWith("/") } ?: ""
            val a = o.getJSONArray("games")
            games = (0 until a.length()).mapNotNull { parse(a.getJSONObject(it)) }
        } catch (_: Exception) { games = emptyList() }
    }

    private fun color(s: String, def: Int) = try { Color.parseColor(s) } catch (_: Exception) { def }

    private fun parse(o: JSONObject): Game? {
        val id = o.optString("id"); val entry = o.optString("entry")
        if (!PackInstaller.isValidId(id) || entry.isEmpty() || entry.startsWith("/") || entry.contains("..") || entry.contains(":") || !entry.startsWith("$id/")) return null
        val pl = o.optJSONObject("players")
        val modes = o.optJSONArray("modes")?.let { m -> (0 until m.length()).map { m.getString(it) } } ?: listOf("solo")
        return Game(id, o.optString("title", id), o.optString("subtitle"), o.optString("description"), o.optString("icon", "🎮"),
            color(o.optString("color1"), 0xFF5E5CE6.toInt()), color(o.optString("color2"), 0xFF3634A3.toInt()), entry, o.optString("category", "Arcade"),
            pl?.optInt("min", 1) ?: 1, pl?.optInt("max", 1) ?: 1, modes, o.optBoolean("net"),
            o.optString("kind") != "pack", o.optString("pack"), o.optLong("size"), o.optString("sha256"), o.optBoolean("featured"))
    }

    fun installed(g: Game) = g.builtin || PackInstaller.isInstalled(dir, g.id)
    fun progress(g: Game): Int? = busy[g.id]
    fun usedBytes() = PackInstaller.sizeOnDisk(dir)
    fun downloaded() = games.filter { !it.builtin && installed(it) }

    /** The address the WebView loads. */
    fun url(g: Game): String = if (g.builtin) ASSET_BASE + g.entry else File(dir, g.entry).toURI().toString().replaceFirst("file:/", "file:///")

    /** Every address a game's page may load from: the bundled games and the downloaded ones. */
    fun allowedPrefixes(): List<String> = listOf(ASSET_BASE, dir.toURI().toString().replaceFirst("file:/", "file:///"))

    // ---- the online server for rooms (optional, set in the Games settings)
    var relay: String
        get() = (Prefs.getString("games_relay", "") ?: "").takeIf { validRelay(it) } ?: ""
        set(v) = Prefs.putString("games_relay", if (validRelay(v.trim())) v.trim() else "")
    fun validRelay(s: String) = (s.startsWith("wss://") || s.startsWith("ws://")) && s.length in 8..200 && s.none { it.isWhitespace() || it == '"' || it == '\'' || it == '<' }

    // ---- downloads
    /** Fetches, verifies and unpacks [g] on the shared background pool. [onChange] runs on the main thread after every progress step. */
    fun download(g: Game, onChange: () -> Unit, onDone: (PackInstaller.Result) -> Unit) {
        if (g.builtin || busy.containsKey(g.id)) return
        busy[g.id] = 0
        Background.io.execute {
            val result = try {
                val bytes = if (baseUrl.isNotEmpty()) fetch(baseUrl + g.pack) { p -> busy[g.id] = p; main.post(onChange) }
                else app.assets.open(g.pack).use { it.readBytes() }
                busy[g.id] = 100; main.post(onChange)
                PackInstaller.install(bytes, g.size, g.sha256, dir, g.id)
            } catch (e: Exception) { PackInstaller.Result(false, "Couldn't download. Check your connection and try again.") }
            busy.remove(g.id)
            main.post { onChange(); onDone(result) }
        }
    }

    private fun fetch(url: String, progress: (Int) -> Unit): ByteArray {
        require(url.startsWith("https://"))
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 15_000; c.instanceFollowRedirects = true
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            if (total > PackInstaller.MAX_PACK_BYTES) throw java.io.IOException("too big")
            val out = ByteArrayOutputStream(if (total > 0) total.toInt() else 16 * 1024)
            val buf = ByteArray(16 * 1024); var read = 0L; var last = -1
            c.inputStream.use { i ->
                while (true) {
                    val n = i.read(buf); if (n < 0) break
                    read += n; if (read > PackInstaller.MAX_PACK_BYTES) throw java.io.IOException("too big")
                    out.write(buf, 0, n)
                    if (total > 0) { val p = (read * 100 / total).toInt(); if (p != last) { last = p; progress(p.coerceAtMost(99)) } }
                }
            }
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    fun remove(g: Game): Boolean = !g.builtin && PackInstaller.remove(dir, g.id)
    fun removeAll() { downloaded().forEach { remove(it) } }

    const val ASSET_BASE = "file:///android_asset/games/"
}
