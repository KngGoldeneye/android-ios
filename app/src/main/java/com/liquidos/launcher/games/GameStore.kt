package com.liquidos.launcher.games

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import com.liquidos.launcher.core.Background
import com.liquidos.launcher.core.Prefs
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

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
    private val internalDir: File get() = File(app.filesDir, "games")
    /** Large single-file games stay in stable internal storage. */
    private val largeDir: File get() = File(app.filesDir, "large-games")
    /**
     * The games folder inside this app's own space on a removable SD card, or null when there is none (or it is not mounted).
     * getExternalFilesDirs needs no storage permission on Android 9.
     */
    fun sdCardDir(): File? = try {
        app.getExternalFilesDirs(null).filterNotNull()
            .firstOrNull { Environment.isExternalStorageRemovable(it) && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
            ?.let { File(it, "games") }
    } catch (_: Exception) { null }
    val onSd: Boolean get() = Prefs.gamesOnSd && sdCardDir() != null
    /** Where downloads are kept: the SD card when you chose that and it is in, otherwise phone storage. */
    val dir: File get() = (if (Prefs.gamesOnSd) sdCardDir() else null) ?: internalDir
    /** Moves the downloads to the SD card (true) or back to phone storage (false). Call off the main thread. Returns how many games were moved. */
    fun moveDownloads(toSd: Boolean): Int {
        val sd = sdCardDir() ?: return 0
        val n = if (toSd) PackInstaller.moveAll(internalDir, sd) else PackInstaller.moveAll(sd, internalDir)
        Prefs.gamesOnSd = toSd
        return n
    }

    private var bundled: GameCatalog.Catalog = GameCatalog.Catalog("", emptyList())
    private val catalogFile: File get() = File(app.filesDir, "games-catalog.json")

    // ---- games imported from a file on the phone or SD card (kept in games/local-xxxxxxxx next to the downloads, listed in a small index file)
    private val indexFile: File get() = File(app.filesDir, "imported-games.json")
    var imported: List<LocalIndex.Item> = emptyList(); private set
    val importedGames: List<Game> get() = imported.map { LocalIndex.toGame(it) }
    fun isImported(g: Game) = LocalGameImporter.isLocalId(g.id)
    fun importedItem(id: String) = imported.firstOrNull { it.id == id }
    fun find(id: String): Game? = games.firstOrNull { it.id == id } ?: importedGames.firstOrNull { it.id == id }
    private fun loadImported() { imported = try { if (indexFile.isFile && indexFile.length() < 1_000_000) LocalIndex.parse(indexFile.readText()) else emptyList() } catch (_: Exception) { emptyList() } }
    private fun saveImported() { try { val tmp = File(app.filesDir, "imported-games.json.tmp"); tmp.writeText(LocalIndex.toJson(imported)); tmp.renameTo(indexFile) } catch (_: Exception) {} }
    fun addImported(item: LocalIndex.Item) { imported = imported.filter { it.id != item.id } + item; saveImported() }
    fun setWarnOff(id: String) { imported = imported.map { if (it.id == id) LocalIndex.Item(it.id, it.title, it.size, it.heavy, it.at, true) else it }; saveImported() }
    /** Free bytes where games are kept (the SD card folder when that is in use, else phone storage). */
    fun freeBytes(): Long = try {
        var d: File? = dir; while (d != null && !d.exists()) d = d.parentFile
        if (d == null) 0L else android.os.StatFs(d.path).availableBytes
    } catch (_: Exception) { 0L }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        loadImported()
        bundled = try { GameCatalog.parse(app.assets.open("games/games.json").bufferedReader().use { it.readText() }) } catch (_: Exception) { null } ?: GameCatalog.Catalog("", emptyList())
        baseUrl = bundled.baseUrl
        val cached = try { if (catalogFile.isFile && catalogFile.length() < GameCatalog.MAX_CATALOG_BYTES) GameCatalog.parse(catalogFile.readText()) else null } catch (_: Exception) { null }
        games = GameCatalog.merge(bundled, cached)
        recoverLargeInstalls()
    }

    /** Repairs large games left half-installed by a crash or power loss (only those with leftovers, so a healthy install is never re-hashed). */
    private fun recoverLargeInstalls() {
        val pending = games.filter {
            it.isLarge && !busy.containsKey(it.id) &&
                (File(largeDir, ".${it.id}-backup").exists() || File(largeDir, ".${it.id}-installing").exists())
        }
        if (pending.isEmpty()) return
        Background.io.execute {
            pending.forEach { LargeGameInstaller.recover(largeDir, it.id, ExpectedLargeGame(it.sha256, it.size)) }
        }
    }

    /**
     * Asks the games site for its current catalog (at most every 6 hours unless [force]) so new and updated games appear without a new APK.
     * Needs [baseUrl]; silent when offline. [done] runs on the main thread with a short message, or null when nothing was asked.
     */
    fun refreshCatalog(force: Boolean = false, done: (String?) -> Unit) {
        if (baseUrl.isEmpty()) { done(if (force) "No games site is set up." else null); return }
        val last = (Prefs.getString("games_catalog_at", "0") ?: "0").toLongOrNull() ?: 0L
        if (!force && System.currentTimeMillis() - last < 6 * 3600_000L) { done(null); return }
        Background.io.execute {
            var msg: String? = null
            try {
                val text = String(fetch(baseUrl + "games.json", GameCatalog.MAX_CATALOG_BYTES.toLong()) { }, Charsets.UTF_8)
                val remote = GameCatalog.parse(text)
                if (remote == null) msg = "The games list couldn't be read."
                else {
                    val before = games.associate { it.id to it.sha256 + it.title }
                    val merged = GameCatalog.merge(bundled, remote)
                    val tmp = File(app.filesDir, "games-catalog.json.tmp"); tmp.writeText(text); tmp.renameTo(catalogFile)
                    Prefs.putString("games_catalog_at", System.currentTimeMillis().toString())
                    val changed = merged.count { before[it.id] != it.sha256 + it.title }
                    main.post { games = merged }
                    msg = if (changed > 0) "$changed new or updated game${if (changed == 1) "" else "s"}." else "You're up to date."
                }
            } catch (_: Exception) { msg = if (force) "Couldn't reach the games site." else null }
            main.post { done(msg) }
        }
    }

    fun installed(g: Game) = g.builtin || if (g.isLarge)
        LargeGameInstaller.isInstalled(largeDir, g.id)
    else PackInstaller.isInstalled(dir, g.id)
    fun progress(g: Game): Int? = busy[g.id]
    fun usedBytes() = PackInstaller.sizeOnDisk(dir) + LargeGameInstaller.sizeOnDisk(largeDir)
    fun downloaded() = games.filter { !it.builtin && installed(it) }

    /** The address the WebView loads. */
    fun url(g: Game): String = when {
        g.builtin -> ASSET_BASE + g.entry
        g.isLarge -> "https://appassets.androidplatform.net/eagler/${g.id}/index.html"
        else -> File(dir, g.entry).toURI().toString().replaceFirst("file:/", "file:///")
    }

    /** Returns only the installed entry file for a validated large game. */
    fun largeGameFile(g: Game): File? {
        if (!g.isLarge || !installed(g)) return null
        return try {
            val root = largeDir.canonicalFile
            val file = File(root, "${g.id}/index.html").canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) null
            else file.takeIf { it.isFile }
        } catch (_: Exception) {
            null
        }
    }

    /** Every address a game's page may load from: the bundled games and the downloaded ones. */
    fun allowedPrefixes(): List<String> = listOf(
        ASSET_BASE,
        dir.toURI().toString().replaceFirst("file:/", "file:///"),
        "https://appassets.androidplatform.net/eagler/"
    )

    // ---- the online server for rooms: what you set in Games settings, else the default that ships with the app (games.json)
    var relay: String
        get() = (Prefs.getString("games_relay", "") ?: "").takeIf { validRelay(it) } ?: bundled.relay
        set(v) = Prefs.putString("games_relay", if (validRelay(v.trim())) v.trim() else "")
    /** What you typed yourself (empty = using the default). */
    val customRelay: String get() = (Prefs.getString("games_relay", "") ?: "").takeIf { validRelay(it) } ?: ""
    val defaultRelay: String get() = bundled.relay
    fun validRelay(s: String) = GameCatalog.validRelay(s)

    // ---- downloads
    /** Fetches, verifies and unpacks [g] on the shared background pool. [onChange] runs on the main thread after every progress step. */
    fun download(g: Game, onChange: () -> Unit, onDone: (PackInstaller.Result) -> Unit) {
        if (g.builtin || busy.containsKey(g.id)) return
        busy[g.id] = 0
        Background.io.execute {
            val result = try {
                if (g.isLarge) {
                    downloadLarge(g) { p ->
                        busy[g.id] = p
                        main.post(onChange)
                    }
                } else {
                    val bundledCopy = { app.assets.open(g.pack).use { it.readBytes() } }
                    val hasBundled = app.assets.list("packs")?.contains(g.id + ".zip") == true
                    val bytes = if (baseUrl.isNotEmpty()) {
                        try {
                            fetch(baseUrl + g.pack, PackInstaller.MAX_PACK_BYTES) { p ->
                                busy[g.id] = p
                                main.post(onChange)
                            }
                        } catch (e: Exception) {
                            if (hasBundled) bundledCopy() else throw e
                        }
                    } else bundledCopy()
                    busy[g.id] = 100
                    main.post(onChange)
                    PackInstaller.install(bytes, g.size, g.sha256, dir, g.id)
                }
            } catch (e: Exception) {
                PackInstaller.Result(false, "Couldn't download. Check your connection and try again.")
            }
            busy.remove(g.id)
            main.post { onChange(); onDone(result) }
        }
    }

    private fun downloadLarge(g: Game, progress: (Int) -> Unit): PackInstaller.Result {
        if (baseUrl.isBlank()) throw java.io.IOException("No download server configured.")
        // refuse before spending the bandwidth: unknown free space counts as not enough
        LargeGameInstaller.checkSpace(largeDir, g.size).let { if (!it.ok) return it }
        val source = File(app.cacheDir, "${g.id}.download")
        try {
            fetchToFile(
                baseUrl.trimEnd('/') + "/" + g.largeFile,
                LargeGameInstaller.MAX_BYTES,
                source,
                progress
            )
            return LargeGameInstaller.install(source, g.size, g.sha256, largeDir, g.id)
        } finally {
            source.delete()
        }
    }

    private fun fetchToFile(
        url: String,
        maxBytes: Long,
        destination: File,
        progress: (Int) -> Unit
    ) {
        require(url.startsWith("https://"))
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = true
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            if (c.url.protocol != "https") throw java.io.IOException("Insecure redirect blocked.")
            val total = c.contentLengthLong
            if (total > maxBytes) throw java.io.IOException("Download too large.")
            destination.parentFile?.mkdirs()
            var read = 0L
            var last = -1
            c.inputStream.use { input ->
                java.io.FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > maxBytes) throw java.io.IOException("Download too large.")
                        output.write(buffer, 0, n)
                        if (total > 0) {
                            val value = (read * 100 / total).toInt().coerceAtMost(99)
                            if (value != last) {
                                last = value
                                progress(value)
                            }
                        }
                    }
                    output.fd.sync()
                }
            }
            if (total >= 0 && read != total) throw java.io.IOException("Incomplete download.")
            progress(100)
        } finally {
            c.disconnect()
        }
    }

    private fun fetch(url: String, maxBytes: Long, progress: (Int) -> Unit): ByteArray {
        require(url.startsWith("https://"))
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 15_000; c.instanceFollowRedirects = true
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            if (total > maxBytes) throw java.io.IOException("too big")
            val out = ByteArrayOutputStream(if (total > 0) total.toInt() else 16 * 1024)
            val buf = ByteArray(16 * 1024); var read = 0L; var last = -1
            c.inputStream.use { i ->
                while (true) {
                    val n = i.read(buf); if (n < 0) break
                    read += n; if (read > maxBytes) throw java.io.IOException("too big")
                    out.write(buf, 0, n)
                    if (total > 0) { val p = (read * 100 / total).toInt(); if (p != last) { last = p; progress(p.coerceAtMost(99)) } }
                }
            }
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    fun remove(g: Game): Boolean {
        if (g.builtin) return false
        val ok = if (g.isLarge) LargeGameInstaller.remove(largeDir, g.id)
        else PackInstaller.remove(dir, g.id)
        if (ok && isImported(g)) { imported = imported.filter { it.id != g.id }; saveImported() }
        return ok
    }
    fun removeAll() { downloaded().forEach { remove(it) } }

    const val ASSET_BASE = "file:///android_asset/games/"
}
