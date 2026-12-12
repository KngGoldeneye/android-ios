package com.liquidos.launcher.games

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Importing a game from a file on the phone or SD card: a single .html page or a .zip web bundle. Plain Kotlin (no Android classes), so it is unit-tested.
 *
 * Nothing is ever read whole into memory. Before importing, [plan] looks only at the file's size, the first 64 KB of an .html page, or a zip's
 * central directory (the list of entries at the end of the file, read by seeking), and says what to warn about. Importing then streams the
 * file through a small buffer into a temporary folder, which replaces nothing until it is complete.
 * Imported games are held to the same rules as downloaded ones where it matters: no ".." or absolute paths, no hidden files, no program
 * files, and a hard limit on the unpacked size (the real bytes written count, not what the zip claims).
 */
object LocalGameImporter {
    const val ID_PREFIX = "local-"
    const val MAX_UNPACKED = 150L * 1024 * 1024
    const val MAX_FILES = 5000
    const val WARN_FILE = 20L * 1024 * 1024
    const val WARN_UNPACKED = 40L * 1024 * 1024
    const val HEADER_BYTES = 64 * 1024
    const val LOW_RAM_BYTES = 2L * 1024 * 1024 * 1024
    private const val MAX_CENTRAL_DIR = 16 * 1024 * 1024
    private val BLOCKED = setOf("apk", "dex", "so", "jar", "exe", "dll", "sh", "bat", "cmd", "msi")
    private val WASM_MARKERS = listOf(".wasm", "webassembly", "agfzbq")
    private val HEAVY_MARKERS = listOf("emscripten", "unityloader", "createunityinstance", ".unityweb", "babylon", "three.module", "three.min", "playcanvas", "godot")

    enum class Kind { HTML, ZIP }
    enum class Warning { LARGE_FILE, LARGE_UNPACKED, WASM, HEAVY_3D }
    enum class Space { OK, BLOCKED, TIGHT_INTERNAL }
    enum class LaunchReason { LOW_RAM, BATTERY_SAVER }

    class ImportException(message: String) : Exception(message)
    class ImportResult(val ok: Boolean, val error: String? = null, val bytes: Long = 0)
    /** Random access to the picked file (a seekable file descriptor on the phone). */
    interface RandomAccess { val length: Long; fun read(pos: Long, len: Int): ByteArray }
    class Entry(val name: String, val size: Long, val encrypted: Boolean)

    /**
     * What an import will do. [unpackedBytes] is null when the zip couldn't be inspected up front (the file isn't seekable); the limits still
     * apply while unpacking. [stripPrefix] is a single top folder to drop, [indexSource] the page that becomes index.html.
     */
    class Plan(val kind: Kind, val archiveBytes: Long, val unpackedBytes: Long?, val warnings: List<Warning>,
               val stripPrefix: String = "", val indexSource: String = "index.html", val error: String? = null) {
        val heavy: Boolean get() = warnings.isNotEmpty()
    }

    fun newId(): String = ID_PREFIX + UUID.randomUUID().toString().replace("-", "").take(8)
    fun isLocalId(id: String) = id.startsWith(ID_PREFIX) && PackInstaller.isValidId(id)

    fun cleanTitle(raw: String?, fallback: String): String {
        val t = (raw ?: "").filter { !it.isISOControl() }.trim().take(40)
        return t.ifEmpty { fallback.filter { !it.isISOControl() }.trim().take(40).ifEmpty { "Imported game" } }
    }

    fun titleFromFileName(name: String?): String = (name ?: "").substringBeforeLast('.', name ?: "").replace('_', ' ').replace('-', ' ').trim().ifEmpty { "Imported game" }

    // ---------------------------------------------------------------------------------------------------- looking at the file
    fun detectKind(name: String?, header: ByteArray): Kind? {
        if (header.size >= 4 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte() && header[2] == 3.toByte() && header[3] == 4.toByte()) return Kind.ZIP
        val n = (name ?: "").lowercase()
        if (n.endsWith(".html") || n.endsWith(".htm")) return Kind.HTML
        val head = String(header, 0, minOf(header.size, 2048), Charsets.ISO_8859_1).lowercase()
        return if ("<html" in head || "<!doctype html" in head) Kind.HTML else null
    }

    /** What the first 64 KB of a page gives away: WebAssembly, or a heavy 3D engine. */
    fun scanHeader(header: ByteArray): List<Warning> {
        val text = String(header, 0, minOf(header.size, HEADER_BYTES), Charsets.ISO_8859_1).lowercase()
        val out = ArrayList<Warning>()
        val rawWasm = (0 until minOf(header.size, HEADER_BYTES) - 3).any { header[it] == 0.toByte() && header[it + 1] == 'a'.code.toByte() && header[it + 2] == 's'.code.toByte() && header[it + 3] == 'm'.code.toByte() }
        if (rawWasm || WASM_MARKERS.any { it in text }) out.add(Warning.WASM)
        if (HEAVY_MARKERS.any { it in text }) out.add(Warning.HEAVY_3D)
        return out
    }

    fun planHtml(size: Long, header: ByteArray): Plan {
        val w = ArrayList<Warning>()
        if (size > WARN_FILE) w.add(Warning.LARGE_FILE)
        w.addAll(scanHeader(header))
        return Plan(Kind.HTML, size, size, w, error = if (size > MAX_UNPACKED) "That file is too big (limit ${PackInstaller.format(MAX_UNPACKED)})." else if (size <= 0) "That file is empty." else null)
    }

    private fun le16(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
    private fun le32(b: ByteArray, p: Int) = le16(b, p).toLong() or (le16(b, p + 2).toLong() shl 16)

    /** The zip's list of entries, read from its central directory at the end of the file. Nothing is unpacked. */
    fun readEntries(ra: RandomAccess): List<Entry> {
        val len = ra.length
        if (len < 22) throw ImportException("That isn't a zip file.")
        val tailLen = minOf(len, 22L + 65535L).toInt()
        val tail = ra.read(len - tailLen, tailLen)
        var p = tail.size - 22
        while (p >= 0 && le32(tail, p) != 0x06054b50L) p--
        if (p < 0) throw ImportException("That isn't a valid zip file.")
        val total = le16(tail, p + 10); val cdSize = le32(tail, p + 12); val cdOff = le32(tail, p + 16)
        if (total == 0xFFFF || cdSize == 0xFFFFFFFFL || cdOff == 0xFFFFFFFFL) throw ImportException("Zip64 archives (over 4 GB) aren't supported.")
        if (cdSize > MAX_CENTRAL_DIR || cdOff + cdSize > len) throw ImportException("That zip file is damaged.")
        val cd = ra.read(cdOff, cdSize.toInt())
        val out = ArrayList<Entry>(total)
        var q = 0
        repeat(total) {
            if (q + 46 > cd.size || le32(cd, q) != 0x02014b50L) throw ImportException("That zip file is damaged.")
            val flags = le16(cd, q + 8); val usize = le32(cd, q + 24)
            val nlen = le16(cd, q + 28); val xlen = le16(cd, q + 30); val clen = le16(cd, q + 32)
            if (usize == 0xFFFFFFFFL || q + 46 + nlen > cd.size) throw ImportException("That zip file is damaged or too large.")
            out.add(Entry(String(cd, q + 46, nlen, Charsets.UTF_8), usize, flags and 1 != 0))
            q += 46 + nlen + xlen + clen
        }
        return out
    }

    fun unsafePath(name: String) = name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":") || name.split("/").any { it == ".." || it == "." || it.isEmpty() }
    /** Files that come along in zips made on a Mac and are simply ignored. */
    fun isJunk(name: String) = name.startsWith("__MACOSX/") || name.split("/").any { it.startsWith(".") }
    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

    fun planZip(entries: List<Entry>, archiveBytes: Long): Plan {
        fun bad(msg: String) = Plan(Kind.ZIP, archiveBytes, null, emptyList(), error = msg)
        val files = entries.filter { !it.name.endsWith("/") }
        if (files.any { unsafePath(it.name) }) return bad("The zip contains an unsafe path, so it was not imported.")
        val real = files.filter { !isJunk(it.name) }
        if (real.isEmpty()) return bad("The zip is empty.")
        if (real.size > MAX_FILES) return bad("The zip has too many files (limit $MAX_FILES).")
        if (real.any { it.encrypted }) return bad("The zip is password protected.")
        real.firstOrNull { ext(it.name) in BLOCKED }?.let { return bad("The zip contains a program file (${it.name.substringAfterLast('/')}), so it was not imported.") }
        val unpacked = real.sumOf { it.size }
        if (unpacked > MAX_UNPACKED) return bad("The zip is ${PackInstaller.format(unpacked)} unpacked; the limit is ${PackInstaller.format(MAX_UNPACKED)}.")
        val names = real.map { it.name }.toSet()
        var prefix = ""; var index = "index.html"
        if ("index.html" !in names) {
            val tops = names.map { it.substringBefore('/') }.toSet()
            if (names.all { '/' in it } && tops.size == 1 && "${tops.first()}/index.html" in names) prefix = tops.first() + "/"
            else {
                val roots = names.filter { '/' !in it && (it.lowercase().endsWith(".html") || it.lowercase().endsWith(".htm")) }
                if (roots.size == 1) index = roots.first()
                else return bad("No index.html found. Put the game's main page at the top of the zip and call it index.html.")
            }
        }
        val w = ArrayList<Warning>()
        if (archiveBytes > WARN_FILE) w.add(Warning.LARGE_FILE)
        if (unpacked > WARN_UNPACKED) w.add(Warning.LARGE_UNPACKED)
        if (names.any { it.lowercase().endsWith(".wasm") }) w.add(Warning.WASM)
        if (names.any { n -> HEAVY_MARKERS.any { it in n.lowercase() } }) w.add(Warning.HEAVY_3D)
        return Plan(Kind.ZIP, archiveBytes, unpacked, w, prefix, index)
    }

    fun errorPlan(msg: String, archiveBytes: Long) = Plan(Kind.ZIP, archiveBytes, null, emptyList(), error = msg)

    /** A zip that can't be searched without reading all of it: only the size warning is possible beforehand. */
    fun planZipUnknown(archiveBytes: Long) = Plan(Kind.ZIP, archiveBytes, null, if (archiveBytes > WARN_FILE) listOf(Warning.LARGE_FILE) else emptyList())

    /** Enough room? At least 2.5 times the archive, and the unpacked game must fit. Internal storage also warns when the game would take over 15% of what is left. */
    fun spaceVerdict(freeBytes: Long, archiveBytes: Long, unpackedBytes: Long?, onSd: Boolean): Space {
        val need = maxOf((archiveBytes * 2.5).toLong(), unpackedBytes ?: 0L)
        if (freeBytes < need) return Space.BLOCKED
        if (!onSd && (unpackedBytes ?: archiveBytes) > freeBytes * 0.15) return Space.TIGHT_INTERNAL
        return Space.OK
    }

    fun launchReasons(heavy: Boolean, sizeOnDisk: Long, warnOff: Boolean, totalRamBytes: Long, lowMemory: Boolean, saverActive: Boolean): List<LaunchReason> {
        if (warnOff || !(heavy || sizeOnDisk > WARN_FILE)) return emptyList()
        val out = ArrayList<LaunchReason>()
        if (lowMemory || (totalRamBytes in 1..LOW_RAM_BYTES)) out.add(LaunchReason.LOW_RAM)
        if (saverActive) out.add(LaunchReason.BATTERY_SAVER)
        return out
    }

    fun warningText(w: Warning, archiveBytes: Long, unpackedBytes: Long?): String = when (w) {
        Warning.LARGE_FILE -> "This file is large (${PackInstaller.format(archiveBytes)}). Large games can take longer to load and use extra memory and battery."
        Warning.LARGE_UNPACKED -> "Unpacked it takes ${PackInstaller.format(unpackedBytes ?: 0)}. Large games can take longer to load and use extra memory and battery."
        Warning.WASM, Warning.HEAVY_3D -> "This game uses WebAssembly or heavy 3D graphics, which may lag, drain battery quickly, or crash on older Android 9 WebViews."
    }.let { it }

    // ---------------------------------------------------------------------------------------------------- importing (streams, never loads the whole file)
    private fun fail(msg: String) = ImportResult(false, msg)

    fun importHtml(input: InputStream, gamesDir: File, id: String): ImportResult {
        if (!isLocalId(id)) return fail("Bad game id")
        gamesDir.mkdirs()
        val tmp = File(gamesDir, ".tmp-import-$id-${UUID.randomUUID().toString().take(8)}")
        try {
            if (!tmp.mkdirs()) return fail("Couldn't create a folder")
            var total = 0L
            File(tmp, "index.html").outputStream().buffered(64 * 1024).use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    total += n
                    if (total > MAX_UNPACKED) return fail("That file is too big (limit ${PackInstaller.format(MAX_UNPACKED)}).")
                    o.write(buf, 0, n)
                }
            }
            if (total == 0L) return fail("That file is empty.")
            return finish(tmp, gamesDir, id, total)
        } catch (e: IOException) {
            return fail("Couldn't copy the file.")
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    fun importZip(input: InputStream, plan: Plan, gamesDir: File, id: String): ImportResult {
        if (!isLocalId(id)) return fail("Bad game id")
        gamesDir.mkdirs()
        val tmp = File(gamesDir, ".tmp-import-$id-${UUID.randomUUID().toString().take(8)}")
        try {
            if (!tmp.mkdirs()) return fail("Couldn't create a folder")
            val root = tmp.canonicalFile
            var files = 0; var total = 0L; var hasIndex = false
            ZipInputStream(input.buffered(64 * 1024)).use { z ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val e = z.nextEntry ?: break
                    var name = e.name
                    if (e.isDirectory) continue
                    if (unsafePath(name)) return fail("The zip contains an unsafe path, so it was not imported.")
                    if (isJunk(name)) continue
                    if (plan.stripPrefix.isNotEmpty()) { if (!name.startsWith(plan.stripPrefix)) continue; name = name.removePrefix(plan.stripPrefix) }
                    if (name == plan.indexSource) name = "index.html"
                    if (ext(name) in BLOCKED) return fail("The zip contains a program file, so it was not imported.")
                    if (++files > MAX_FILES) return fail("The zip has too many files (limit $MAX_FILES).")
                    val out = File(root, name).canonicalFile
                    if (!out.path.startsWith(root.path + File.separator)) return fail("The zip contains an unsafe path, so it was not imported.")
                    out.parentFile?.mkdirs()
                    out.outputStream().buffered(64 * 1024).use { o ->
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            total += n
                            if (total > MAX_UNPACKED) return fail("The zip is too big once unpacked (limit ${PackInstaller.format(MAX_UNPACKED)}).")
                            o.write(buf, 0, n)
                        }
                    }
                    if (name == "index.html") hasIndex = true
                }
            }
            if (!hasIndex) return fail("No index.html found in the zip.")
            return finish(tmp, gamesDir, id, total)
        } catch (e: IOException) {
            return fail("Couldn't unpack the zip. Is it damaged?")
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    private fun finish(tmp: File, gamesDir: File, id: String, bytes: Long): ImportResult {
        val dest = File(gamesDir, id)
        if (dest.exists() && !dest.deleteRecursively()) return fail("Couldn't replace the old copy")
        if (!tmp.renameTo(dest)) return fail("Couldn't finish importing")
        return ImportResult(true, null, bytes)
    }
}
