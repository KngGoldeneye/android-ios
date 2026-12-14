package com.liquidos.launcher.games

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Installs large, single-file games without loading them into memory. */
object LargeGameInstaller {
    const val MAX_BYTES = 100L * 1024L * 1024L

    fun isInstalled(root: File, id: String): Boolean =
        PackInstaller.isValidId(id) &&
        File(root, "$id/index.html").let { it.isFile && it.length() > 0L }

    fun install(
        source: File,
        expectedSize: Long,
        expectedSha256: String,
        root: File,
        id: String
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
        val expectedHash = expectedSha256.lowercase()

        fun valid(file: File): Boolean {
            val entry = File(file, "index.html")
            return entry.isFile && entry.length() == expectedSize &&
                sha256(entry) == expectedHash
        }

        return try {
            if (!root.exists() && !root.mkdirs())
                throw java.io.IOException("Could not create install folder.")

            // Recover a previous interrupted installation without discarding its backup.
            if (backup.exists()) {
                if (target.exists()) {
                    if (!valid(target))
                        throw java.io.IOException("Recovery files need manual attention.")
                    if (!deleteTree(backup))
                        throw java.io.IOException("Could not clean recovered backup.")
                    return PackInstaller.Result(true)
                }
                if (!backup.renameTo(target))
                    throw java.io.IOException("Could not restore previous installation.")
            }

            if (!deleteTree(staging) || !staging.mkdirs())
                throw java.io.IOException("Could not create staging folder.")

            val stagedFile = File(staging, "index.html")
            source.copyTo(stagedFile, overwrite = true)
            if (stagedFile.length() != expectedSize || sha256(stagedFile) != expectedHash)
                throw java.io.IOException("Download verification failed.")

            if (target.exists() && !target.renameTo(backup))
                throw java.io.IOException("Could not preserve previous installation.")

            if (!staging.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                throw java.io.IOException("Could not finish installation.")
            }

            if (!valid(target)) {
                deleteTree(target)
                if (backup.exists()) backup.renameTo(target)
                throw java.io.IOException("Final installation verification failed.")
            }

            deleteTree(backup)
            PackInstaller.Result(true)
        } catch (_: Exception) {
            // Never remove the backup on failure; the next install can recover it.
            PackInstaller.Result(false, "Installation failed. Your previous copy was preserved.")
        } finally {
            deleteTree(staging)
        }
    }

    fun remove(root: File, id: String): Boolean {
        if (!PackInstaller.isValidId(id)) return false
        return deleteTree(File(root, id))
    }

    fun sizeOnDisk(root: File): Long =
        if (!root.exists()) 0L
        else root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deleteTree(file: File): Boolean {
        if (!file.exists()) return true
        if (file.isDirectory) file.listFiles()?.forEach { deleteTree(it) }
        return file.delete()
    }
}
