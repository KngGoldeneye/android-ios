package com.liquidos.launcher.games

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Installs and removes downloaded game packs. Plain Java/Kotlin on purpose (no Android classes), so it can be unit-tested.
 *
 * A pack is a zip with the game's files at its root (index.html, ...). Before anything is written the download must match the
 * size and sha256 recorded in the catalog; every entry is then checked (no "..", no absolute paths, only web-game file types,
 * limits on count and unpacked size) and unpacked into a temporary folder, which replaces the old install only if everything passed.
 */
object PackInstaller {
    const val MAX_PACK_BYTES = 5L * 1024 * 1024
    const val MAX_UNPACKED_BYTES = 20L * 1024 * 1024
    const val MAX_FILES = 200
    private val ID = Regex("[a-z0-9-]{1,40}")
    private val ALLOWED = setOf("html", "js", "css", "json", "png", "jpg", "jpeg", "webp", "gif", "svg", "mp3", "ogg", "wav", "woff2", "txt")

    class Result(val ok: Boolean, val error: String? = null)

    fun sha256(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    fun isValidId(id: String) = ID.matches(id)

    /** [expectedSize] of 0 skips the size check; [expectedSha256] must always match. */
    fun install(zip: ByteArray, expectedSize: Long, expectedSha256: String, gamesDir: File, id: String): Result {
        if (!isValidId(id)) return Result(false, "Bad game id")
        if (zip.size > MAX_PACK_BYTES) return Result(false, "The download is too big")
        if (expectedSize > 0 && zip.size.toLong() != expectedSize) return Result(false, "The download is the wrong size")
        if (!sha256(zip).equals(expectedSha256, ignoreCase = true)) return Result(false, "The download did not match its fingerprint")
        gamesDir.mkdirs()
        val tmp = File(gamesDir, ".tmp-$id-${UUID.randomUUID().toString().take(8)}")
        try {
            if (!tmp.mkdirs()) return Result(false, "Couldn't create a folder")
            val root = tmp.canonicalFile
            var files = 0; var total = 0L; var hasIndex = false
            ZipInputStream(ByteArrayInputStream(zip)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name
                    if (e.isDirectory) continue
                    if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":") || name.split("/").any { it == ".." || it == "." || it.isEmpty() })
                        return Result(false, "The pack contains an unsafe path")
                    if (name.split("/").any { it.startsWith(".") }) return Result(false, "The pack contains a hidden file")
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext !in ALLOWED) return Result(false, "The pack contains a file type that isn't allowed")
                    if (++files > MAX_FILES) return Result(false, "The pack has too many files")
                    val out = File(root, name).canonicalFile
                    if (!out.path.startsWith(root.path + File.separator)) return Result(false, "The pack contains an unsafe path")
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            total += n
                            if (total > MAX_UNPACKED_BYTES) return Result(false, "The pack is too big once unpacked")
                            o.write(buf, 0, n)
                        }
                    }
                    if (name == "index.html") hasIndex = true
                }
            }
            if (!hasIndex) return Result(false, "The pack has no index.html")
            val dest = File(gamesDir, id)
            if (dest.exists() && !dest.deleteRecursively()) return Result(false, "Couldn't replace the old copy")
            if (!tmp.renameTo(dest)) return Result(false, "Couldn't finish installing")
            return Result(true)
        } catch (e: IOException) {
            return Result(false, "The download couldn't be unpacked")
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    fun remove(gamesDir: File, id: String): Boolean {
        if (!isValidId(id)) return false
        val d = File(gamesDir, id)
        return !d.exists() || d.deleteRecursively()
    }

    /**
     * Moves every installed game folder from [from] to [to] (downloads switching between phone storage and the SD card). Each game is
     * copied to a temporary folder, checked by size and only then swapped in and deleted from the old place; a game that fails is left
     * where it was. Returns how many were moved.
     */
    fun moveAll(from: File, to: File): Int {
        if (!from.isDirectory || from.canonicalPath == to.canonicalPath) return 0
        if (!to.isDirectory && !to.mkdirs()) return 0
        var moved = 0
        for (d in from.listFiles().orEmpty()) {
            if (!d.isDirectory || !isInstalled(from, d.name)) continue
            val tmp = File(to, ".tmp-move-${d.name}"); val dst = File(to, d.name)
            try {
                tmp.deleteRecursively(); d.copyRecursively(tmp, overwrite = true)
                if (sizeOnDisk(tmp) != sizeOnDisk(d)) { tmp.deleteRecursively(); continue }
                dst.deleteRecursively()
                if (tmp.renameTo(dst)) { d.deleteRecursively(); moved++ } else tmp.deleteRecursively()
            } catch (_: Exception) { tmp.deleteRecursively() }
        }
        return moved
    }

    fun isInstalled(gamesDir: File, id: String) = isValidId(id) && File(gamesDir, "$id/index.html").isFile

    fun sizeOnDisk(dir: File): Long = if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** "4.8 KB", "1.2 MB" */
    fun format(bytes: Long): String = when {
        bytes < 1024 -> "$bytes bytes"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    }
}
