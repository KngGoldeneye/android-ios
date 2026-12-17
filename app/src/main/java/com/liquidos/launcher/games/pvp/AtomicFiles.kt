package com.liquidos.launcher.games.pvp

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** Safe file primitives for PvP data: temp file, sync, rename, checksum, and canonical-path containment. Pure java.io, so it runs in JVM unit tests. */
object AtomicFiles {
    const val BUFFER = 64 * 1024

    /** Writes [bytes] to a temp file next to [target], syncs it, then renames it over [target]. Readers never see a half-written file. */
    fun writeAtomic(target: File, bytes: ByteArray) {
        val parent = target.absoluteFile.parentFile ?: throw IOException("no parent")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("cannot create ${parent.name}")
        val tmp = File(parent, ".${target.name}.tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.flush(); it.fd.sync() }
        if (!tmp.renameTo(target)) {
            // some file systems refuse to rename over an existing file: keep the old copy until the new one is in place
            val backup = File(parent, ".${target.name}.old")
            if (target.exists() && !target.renameTo(backup)) { tmp.delete(); throw IOException("cannot replace ${target.name}") }
            if (!tmp.renameTo(target)) { backup.renameTo(target); tmp.delete(); throw IOException("cannot finish ${target.name}") }
            backup.delete()
        }
    }

    fun sha256(file: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(BUFFER)
        FileInputStream(file).use { i -> while (true) { val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Streams [src] to [dst] in 64 KB pieces and returns the SHA-256 of what was written. Never loads the file into memory. */
    fun copyHashing(src: File, dst: File): String {
        dst.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("cannot create folder") }
        val d = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(BUFFER)
        FileInputStream(src).use { i -> FileOutputStream(dst).use { o ->
            while (true) { val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n); o.write(buf, 0, n) }
            o.flush(); o.fd.sync()
        } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    /** Resolves [rel] under [root] and refuses anything that escapes it (.., absolute paths, symlinks out of the tree). Returns null if unsafe. */
    fun resolveInside(root: File, rel: String): File? {
        if (rel.isEmpty() || rel.startsWith("/") || rel.startsWith("\\") || rel.contains('\u0000') || rel.split('/', '\\').any { it == ".." }) return null
        val base = root.canonicalFile; val f = File(base, rel).canonicalFile
        return if (f.path == base.path || f.path.startsWith(base.path + File.separator)) f else null
    }
    fun isInside(root: File, f: File): Boolean { val b = root.canonicalFile.path; val p = f.canonicalFile.path; return p == b || p.startsWith(b + File.separator) }

    /** Deletes a tree, but only if it lies inside [root] (and is not [root] itself). Symlinks are removed, never followed. */
    fun deleteTreeInside(root: File, target: File): Boolean {
        if (!target.exists() && !java.nio.file.Files.isSymbolicLink(target.toPath())) return true
        val b = root.canonicalFile; val parent = target.absoluteFile.parentFile?.canonicalFile ?: return false
        val t = File(parent, target.name)
        if (!(parent.path == b.path || parent.path.startsWith(b.path + File.separator))) return false
        fun rm(f: File): Boolean {
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) return f.delete()
            if (f.isDirectory) f.listFiles()?.forEach { rm(it) }
            return f.delete()
        }
        return rm(t)
    }
    fun treeBytes(root: File): Long = if (!root.exists()) 0L else root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

/** Free space is injected so tests can simulate a full disk. 0 means "unknown". */
fun interface SpaceProbe { fun freeBytes(dir: File): Long }
object RealSpace : SpaceProbe { override fun freeBytes(dir: File): Long { var d: File? = dir; while (d != null && !d.exists()) d = d.parentFile; return d?.usableSpace ?: 0L } }
