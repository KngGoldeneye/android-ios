package com.liquidos.launcher.games

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Installs large, single-file games without loading them into memory.
 *
 * Layout under [root]: `<id>/` (installed), `.<id>-installing/` (staging), `.<id>-backup/` (previous copy during a replace).
 * Every installed folder carries `index.html.sha256` (see [LargeGameChecksum]); it is written inside staging before the folder is
 * renamed into place, so the checksum always travels with the data. Interrupted installs are recovered by [recover], which only ever
 * deletes data that is provably worthless or provably superseded by a verified copy, and refuses to act when storage cannot be read.
 */
object LargeGameInstaller {
    const val MAX_BYTES = 100L * 1024L * 1024L
    private const val MARGIN_BYTES = 16L * 1024L * 1024L
    private val locks = ConcurrentHashMap<String, Any>()
    private fun lock(root: File, id: String) = locks.getOrPut(root.absolutePath + "/" + id) { Any() }

    /** Free space needed BEFORE downloading [size] bytes: the downloaded file plus its staged copy, plus 16 MiB of margin. */
    fun requiredFreeBytes(size: Long) = 2L * size + MARGIN_BYTES

    /** Free space still needed once the download is on disk: only the staged copy (the old copy is already counted as used), plus the margin. */
    fun requiredFreeBytesAfterDownload(size: Long) = size + MARGIN_BYTES

    /** Cheap check used on every screen refresh (no hashing). A copy whose own checksum record disagrees with its length is not installed. */
    fun isInstalled(root: File, id: String): Boolean {
        if (!PackInstaller.isValidId(id)) return false
        val entry = File(root, "$id/index.html")
        if (!entry.isFile || entry.length() <= 0L) return false
        val record = try {
            File(root, "$id/${LargeGameChecksum.FILE}").takeIf { it.isFile && it.length() <= 256 }?.readText()?.let { LargeGameChecksum.parse(it) }
        } catch (_: Exception) { null }
        return record == null || record.second == entry.length()
    }

    /** Fails (without changing anything) when free space is unknown or too low: [requiredFreeBytes] before the download, [requiredFreeBytesAfterDownload] once [downloaded]. */
    fun checkSpace(root: File, size: Long, storage: StorageProbe = FileStorageProbe, downloaded: Boolean = false): PackInstaller.Result {
        val free = try { storage.usableBytes(root) } catch (_: Exception) { null }
            ?: return PackInstaller.Result(false, "Couldn't check free storage space, so nothing was downloaded.")
        return if (free < (if (downloaded) requiredFreeBytesAfterDownload(size) else requiredFreeBytes(size))) PackInstaller.Result(false, "Not enough free storage space for this game.")
        else PackInstaller.Result(true)
    }

    /** Repairs what an interrupted install or replacement left behind. Idempotent. [expected] is what the catalog wants, if known. */
    fun recover(root: File, id: String, expected: ExpectedLargeGame?, fs: LargeGameFs = JavaLargeGameFs): LargeGameRecovery {
        if (!PackInstaller.isValidId(id)) return LargeGameRecovery(true, emptyList(), -1, emptyList(), "Invalid game ID.")
        return synchronized(lock(root, id)) {
            try { LargeGameRecoveryEngine.recover(fs, root, id, expected) }
            catch (e: IOException) { LargeGameRecovery(true, emptyList(), -1, emptyList(), "Recovery stopped: ${e.message}") }
        }
    }

    fun install(
        source: File,
        expectedSize: Long,
        expectedSha256: String,
        root: File,
        id: String,
        fs: LargeGameFs = JavaLargeGameFs,
        storage: StorageProbe = FileStorageProbe
    ): PackInstaller.Result {
        if (!PackInstaller.isValidId(id))
            return PackInstaller.Result(false, "Invalid game ID.")
        if (expectedSize <= 0L || expectedSize > MAX_BYTES ||
            !expectedSha256.matches(Regex("[0-9a-fA-F]{64}")))
            return PackInstaller.Result(false, "Invalid download details.")
        if (!source.isFile || source.length() != expectedSize)
            return PackInstaller.Result(false, "Downloaded file size doesn't match.")

        val staging = File(root, ".$id-installing")
        val target = File(root, id)
        val backup = File(root, ".$id-backup")
        val hash = expectedSha256.lowercase()
        val expected = ExpectedLargeGame(hash, expectedSize)

        return synchronized(lock(root, id)) {
            try {
                if (!fs.exists(root) && !fs.mkdirs(root)) throw IOException("Could not create install folder.")

                // 1. finish or undo whatever an earlier interruption left; never go on when the state is unclear
                val rec = LargeGameRecoveryEngine.recover(fs, root, id, expected)
                if (rec.refused)
                    return@synchronized PackInstaller.Result(false, "Installation stopped: the existing files need manual attention. Remove the game and try again.")
                if (rec.actions.isNotEmpty() && rec.targetRank == 3) return@synchronized PackInstaller.Result(true)   // an interrupted install had in fact finished

                // 2. space (recovery may have freed some); unknown space is not unlimited space
                val space = checkSpace(root, expectedSize, storage, downloaded = true)
                if (!space.ok) return@synchronized space

                // 3. stage: copy, verify, then write the checksum record next to the data
                if (fs.exists(staging) && !fs.deleteTree(staging)) throw IOException("Could not clear staging folder.")
                if (!fs.mkdirs(staging)) throw IOException("Could not create staging folder.")
                val stagedFile = File(staging, LargeGameChecksum.ENTRY)
                fs.copy(source, stagedFile)
                if (fs.length(stagedFile) != expectedSize || fs.sha256(stagedFile) != hash)
                    throw IOException("Download verification failed.")
                fs.writeTextAtomically(File(staging, LargeGameChecksum.FILE), LargeGameChecksum.text(hash, expectedSize))

                // 4. swap: old -> backup, staging -> target. A crash anywhere in here is repaired by recover().
                val hadTarget = fs.exists(target)
                if (hadTarget) {
                    if (fs.exists(backup)) throw IOException("Recovery files need manual attention.")
                    if (!fs.rename(target, backup)) throw IOException("Could not preserve previous installation.")
                }
                if (!fs.rename(staging, target)) {
                    // putting the old copy back may itself fail; it then stays in the backup folder and recover() restores it
                    if (hadTarget) fs.rename(backup, target)
                    throw IOException("Could not finish installation.")
                }

                // 5. prove the new copy, else go back to the old one
                val after = LargeGameRecoveryEngine.inspect(fs, target, expected, true)
                if (after.state != LargeGameState.VERIFIED || !after.matchesExpected) {
                    if (fs.deleteTree(target) && hadTarget) fs.rename(backup, target)
                    throw IOException("Final installation verification failed.")
                }
                if (hadTarget) fs.deleteTree(backup)   // a failure here is harmless: recover() removes it later
                PackInstaller.Result(true)
            } catch (_: Exception) {
                // Never remove the backup on failure; the next install or recovery can restore it.
                PackInstaller.Result(false, "Installation failed. Your previous copy was preserved.")
            } finally {
                try { if (fs.exists(staging)) fs.deleteTree(staging) } catch (_: Exception) {}
            }
        }
    }

    /** Removes the game completely (installed copy, interrupted staging and backup): this is the user's explicit choice. */
    fun remove(root: File, id: String, fs: LargeGameFs = JavaLargeGameFs): Boolean {
        if (!PackInstaller.isValidId(id)) return false
        return synchronized(lock(root, id)) {
            val a = fs.deleteTree(File(root, id))
            val b = fs.deleteTree(File(root, ".$id-installing"))
            val c = fs.deleteTree(File(root, ".$id-backup"))
            a && b && c
        }
    }

    fun sizeOnDisk(root: File): Long =
        if (!root.exists()) 0L
        else root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
