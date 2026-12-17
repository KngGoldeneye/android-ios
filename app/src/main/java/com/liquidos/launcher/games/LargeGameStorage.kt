package com.liquidos.launcher.games

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** File operations the large-game installer uses. Injectable so tests can fail, or "crash", any single step. */
interface LargeGameFs {
    fun exists(f: File): Boolean
    fun isFile(f: File): Boolean
    fun isDirectory(f: File): Boolean
    fun length(f: File): Long
    /** Names directly inside [dir]; null when they cannot be read. */
    fun list(dir: File): List<String>?
    fun mkdirs(dir: File): Boolean
    fun rename(from: File, to: File): Boolean
    fun deleteTree(f: File): Boolean
    /** Streams [src] to [dst] and syncs it to disk. Never reads the whole file into memory. */
    fun copy(src: File, dst: File)
    /** SHA-256 computed in 64 KiB chunks. */
    fun sha256(f: File): String
    /** Small text file: null when it does not exist; IOException when it exists but cannot be read. */
    fun readSmallText(f: File, maxBytes: Int): String?
    /** Writes [text] to a temporary sibling, syncs it, then renames it over [f]. */
    fun writeTextAtomically(f: File, text: String)
}

/** Free space where [dir] lives; null means it could not be measured (never "unlimited"). */
interface StorageProbe {
    fun usableBytes(dir: File): Long?
}

object JavaLargeGameFs : LargeGameFs {
    override fun exists(f: File) = f.exists()
    override fun isFile(f: File) = f.isFile
    override fun isDirectory(f: File) = f.isDirectory
    override fun length(f: File) = f.length()
    override fun list(dir: File) = dir.list()?.toList()
    override fun mkdirs(dir: File) = dir.isDirectory || dir.mkdirs()
    override fun rename(from: File, to: File) = from.renameTo(to)
    override fun deleteTree(f: File): Boolean {
        if (!f.exists()) return true
        if (f.isDirectory) f.listFiles()?.forEach { deleteTree(it) }
        return f.delete()
    }
    override fun copy(src: File, dst: File) {
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                out.flush(); out.fd.sync()
            }
        }
    }
    override fun sha256(f: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    override fun readSmallText(f: File, maxBytes: Int): String? {
        if (!f.exists()) return null
        if (f.length() > maxBytes) throw IOException("unexpectedly large file")
        return f.readText(Charsets.UTF_8)
    }
    override fun writeTextAtomically(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        FileOutputStream(tmp).use { it.write(text.toByteArray(Charsets.UTF_8)); it.flush(); it.fd.sync() }
        if (!tmp.renameTo(f)) throw IOException("Could not write ${f.name}")
    }
}

/** java.io only (no android.os.StatFs), so it is usable from plain JVM tests. 0 or a failure counts as unknown. */
// usableSpace is the stricter (smaller) figure; the quota-aware getAllocatableBytes could overstate what a download may use.
@Suppress("UsableSpace")
object FileStorageProbe : StorageProbe {
    override fun usableBytes(dir: File): Long? = try {
        var d: File? = dir
        while (d != null && !d.exists()) d = d.parentFile
        d?.usableSpace?.takeIf { it > 0L }
    } catch (_: Exception) { null }
}

enum class LargeGameState {
    /** Nothing there. */
    ABSENT,
    /** A folder without a usable index.html. */
    EMPTY,
    /** Its own checksum record proves the data is damaged. */
    BROKEN,
    /** The data matches the checksum recorded with it. */
    VERIFIED,
    /** Data without a usable checksum record (legacy install, missing / corrupt / half-written checksum). */
    UNVERIFIED,
    /** The storage could not be read, so nothing may be decided (or deleted) from it. */
    UNKNOWN
}

/** What the catalog says the installation should be. */
class ExpectedLargeGame(val sha256: String, val size: Long)

class LargeGameInspection(val state: LargeGameState, val matchesExpected: Boolean, val detail: String, val promotable: Boolean = true) {
    /** 3 = verified or provably the wanted file, 2 = verified (other version), 1 = unverified, 0 = worthless, -1 = unknown. */
    val rank: Int get() = when {
        state == LargeGameState.UNKNOWN -> -1
        (state == LargeGameState.VERIFIED || state == LargeGameState.UNVERIFIED) && matchesExpected -> 3
        state == LargeGameState.VERIFIED -> 2
        state == LargeGameState.UNVERIFIED -> 1
        else -> 0
    }
}

class LargeGameRecovery(val refused: Boolean, val actions: List<String>, val targetRank: Int, val preserved: List<String>, val message: String? = null)

/** The checksum that travels inside a staged installation folder (so renaming the folder moves it too). */
object LargeGameChecksum {
    const val ENTRY = "index.html"
    const val FILE = "index.html.sha256"
    private val FORMAT = Regex("sha256=([0-9a-f]{64})\nsize=([0-9]{1,12})\n")

    fun text(sha256: String, size: Long) = "sha256=${sha256.lowercase()}\nsize=$size\n"
    fun parse(text: String): Pair<String, Long>? =
        FORMAT.matchEntire(text)?.let { it.groupValues[1] to (it.groupValues[2].toLongOrNull() ?: return null) }
}

internal object LargeGameRecoveryEngine {
    private const val SIDE_CAR_MAX = 256

    fun inspect(fs: LargeGameFs, dir: File, expected: ExpectedLargeGame?, present: Boolean): LargeGameInspection {
        if (!present) return LargeGameInspection(LargeGameState.ABSENT, false, "absent")
        try {
            if (!fs.isDirectory(dir)) return LargeGameInspection(LargeGameState.UNKNOWN, false, "not a folder")
            val names = fs.list(dir) ?: return LargeGameInspection(LargeGameState.UNKNOWN, false, "cannot list")
            val entry = File(dir, LargeGameChecksum.ENTRY)
            val hasEntry = LargeGameChecksum.ENTRY in names && fs.isFile(entry)
            val length = if (hasEntry) fs.length(entry) else 0L
            if (length <= 0L) {
                val others = names.filter { it != LargeGameChecksum.ENTRY && it != LargeGameChecksum.FILE && it != LargeGameChecksum.FILE + ".tmp" }
                // unknown extra files are somebody's data: keep them (UNVERIFIED), only a truly empty shell is EMPTY
                return if (others.isEmpty()) LargeGameInspection(LargeGameState.EMPTY, false, "no index.html")
                else LargeGameInspection(LargeGameState.UNVERIFIED, false, "unexpected files, no index.html", promotable = false)
            }
            val record = fs.readSmallText(File(dir, LargeGameChecksum.FILE), SIDE_CAR_MAX)?.let { LargeGameChecksum.parse(it) }
            if (record != null) {
                val (sha, size) = record
                if (length != size) return LargeGameInspection(LargeGameState.BROKEN, false, "size differs from its checksum record")
                if (fs.sha256(entry) != sha) return LargeGameInspection(LargeGameState.BROKEN, false, "content differs from its checksum record")
                return LargeGameInspection(LargeGameState.VERIFIED, expected != null && sha == expected.sha256 && size == expected.size, "verified")
            }
            // no usable record: only hash when it could be the wanted file
            val matches = expected != null && length == expected.size && fs.sha256(entry) == expected.sha256
            return LargeGameInspection(LargeGameState.UNVERIFIED, matches, "no usable checksum record")
        } catch (e: Exception) {
            return LargeGameInspection(LargeGameState.UNKNOWN, false, "unreadable: ${e.message}")
        }
    }

    /** Writes the checksum record for data already proven to match [sha256]. */
    fun heal(fs: LargeGameFs, dir: File, sha256: String, size: Long): Boolean = try {
        fs.writeTextAtomically(File(dir, LargeGameChecksum.FILE), LargeGameChecksum.text(sha256, size)); true
    } catch (_: Exception) { false }

    fun recover(fs: LargeGameFs, root: File, id: String, expected: ExpectedLargeGame?): LargeGameRecovery {
        val target = File(root, id)
        val backup = File(root, ".$id-backup")
        val staging = File(root, ".$id-installing")
        val actions = mutableListOf<String>()
        fun refuse(why: String) = LargeGameRecovery(true, actions, -1, emptyList(), why)

        if (!fs.exists(root)) return LargeGameRecovery(false, actions, 0, emptyList())
        val names = fs.list(root) ?: return refuse("The games folder cannot be read.")
        var t = inspect(fs, target, expected, id in names)
        var b = inspect(fs, backup, expected, backup.name in names)
        var s = inspect(fs, staging, expected, staging.name in names)
        if (listOf(t, b, s).any { it.state == LargeGameState.UNKNOWN })
            return refuse("The storage state could not be established (target: ${t.detail}, backup: ${b.detail}, staging: ${s.detail}).")

        // 1. make the target usable when it is missing or worthless
        if (t.rank <= 0) {
            val candidates = listOf(s to staging, b to backup).filter { (i, _) -> i.promotable && i.rank >= (if (i === s) 2 else 1) }
            val best = candidates.maxByOrNull { it.first.rank }   // staging wins ties (listed first)
            if (best != null) {
                if (t.state != LargeGameState.ABSENT) {
                    if (!fs.deleteTree(target)) return LargeGameRecovery(true, actions, t.rank, emptyList(), "Could not clear the damaged installation.")
                    actions += "deleted ${t.state.name.lowercase()} target"
                }
                if (!fs.rename(best.second, target)) return LargeGameRecovery(true, actions, 0, emptyList(), "Could not restore ${best.second.name}.")
                actions += "restored ${best.second.name} as target"
                t = best.first
                if (best.second === staging) s = LargeGameInspection(LargeGameState.ABSENT, false, "promoted") else b = LargeGameInspection(LargeGameState.ABSENT, false, "promoted")
            }
        }

        // 2. a target that is the wanted file but has no record gets one
        if (t.state == LargeGameState.UNVERIFIED && t.matchesExpected && expected != null)
            if (heal(fs, target, expected.sha256, expected.size)) actions += "wrote missing checksum record"

        // 3. leftovers. Staging never holds the only good copy once step 1 ran, so it always goes.
        val preserved = mutableListOf<String>()
        if (s.state != LargeGameState.ABSENT) {
            if (fs.deleteTree(staging)) actions += "deleted staging" else preserved += staging.name
        }
        if (b.state != LargeGameState.ABSENT) {
            // Folders of unknown files are never ours to delete. A backup is superseded once the target is the wanted file, or is itself
            // verified and the backup is no better than verified (an unverified backup might be newer, so it stays).
            val deletable = b.promotable && (b.rank <= 0 || t.rank == 3 || (t.rank == 2 && b.rank == 2))
            if (deletable && fs.deleteTree(backup)) actions += "deleted ${if (b.rank <= 0) "worthless" else "superseded"} backup"
            else preserved += backup.name
        }
        return LargeGameRecovery(false, actions, t.rank, preserved)
    }
}
