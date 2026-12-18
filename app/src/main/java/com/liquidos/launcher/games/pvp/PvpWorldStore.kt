package com.liquidos.launcher.games.pvp

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * App-private storage for PvP worlds (converted copies). Layout under [root] (normally filesDir/pvp):
 *   worlds/<id>/   verified copies      tmp/<opId>/  copies in progress     journal/<opId>.json  recovery journal
 *   worlds.json    registry (written atomically, only after a copy is verified)
 * The SOURCE a copy is made from is only ever read. It lies outside [root] and no code here deletes or rewrites it.
 */
class PvpWorldStore(val root: File, private val space: SpaceProbe = RealSpace, private val hook: IoHook = IoHook.NONE) {
    /** Test seam: called before each file is copied (lets a test simulate the process dying mid-copy). */
    fun interface IoHook { fun beforeFile(opId: String, index: Int); companion object { val NONE = IoHook { _, _ -> } } }

    data class World(val id: String, val name: String, val sourceId: String, val createdAt: Long, val bytes: Long, val files: Int, val manifestSha: String)
    sealed class Result {
        data class Created(val world: World) : Result()
        data class AlreadyConverted(val world: World) : Result()
        data class InsufficientSpace(val needed: Long, val free: Long) : Result()
        object SpaceUnknown : Result()
        data class Failed(val reason: String) : Result()
    }

    private val worldsDir get() = File(root, "worlds")
    private val tmpDir get() = File(root, "tmp")
    private val journalDir get() = File(root, "journal")
    private val registryFile get() = File(root, "worlds.json")

    companion object {
        const val MAX_FILES = 20000
        const val MAX_BYTES = 2L * 1024 * 1024 * 1024
        const val UNKNOWN_SPACE_LIMIT = 1L * 1024 * 1024
        private val ID = Regex("[a-z0-9-]{1,40}")
        fun validId(s: String) = ID.matches(s)
    }

    // ------------------------------------------------------------------------------------------ registry
    fun worlds(): List<World> {
        val f = registryFile
        val text = try { if (f.isFile && f.length() < 4L * 1024 * 1024) f.readText() else return emptyList() } catch (_: Exception) { return emptyList() }
        return try {
            val a = JSONArray(text); val out = ArrayList<World>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("id"); if (!validId(id)) continue
                out.add(World(id, o.optString("name").take(60), o.optString("sourceId").take(80), o.optLong("createdAt"), o.optLong("bytes"), o.optInt("files"), o.optString("manifestSha")))
            }
            out
        } catch (_: Exception) { emptyList() }
    }
    private fun saveRegistry(list: List<World>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("sourceId", it.sourceId).put("createdAt", it.createdAt).put("bytes", it.bytes).put("files", it.files).put("manifestSha", it.manifestSha)) }
        AtomicFiles.writeAtomic(registryFile, a.toString().toByteArray())
    }
    private fun uniqueName(base: String, existing: List<World>): String {
        val names = existing.map { it.name }.toSet(); if (base !in names) return base
        var n = 2; while ("$base ($n)" in names) n++; return "$base ($n)"
    }

    // ------------------------------------------------------------------------------------------ journal
    private fun writeJournal(opId: String, state: String, extra: JSONObject? = null) {
        val o = extra ?: JSONObject(); o.put("id", opId).put("state", state).put("at", System.currentTimeMillis())
        AtomicFiles.writeAtomic(File(journalDir, "$opId.json"), o.toString().toByteArray())
    }
    private fun readJournal(f: File): JSONObject? = try { JSONObject(f.readText()) } catch (_: Exception) { null }

    // ------------------------------------------------------------------------------------------ conversion (copy-first)
    /**
     * Copies the files under [source] into a new PvP world. The original is never modified. Steps: plan and check space, copy with hashing into tmp,
     * verify the copy from disk against the source hashes, rename into worlds/, and only then register it. [sourceId] makes the call idempotent.
     */
    fun convert(source: File, sourceId: String, displayName: String, now: Long = System.currentTimeMillis()): Result {
        if (!validId(sourceId)) return Result.Failed("bad source id")
        worlds().firstOrNull { it.sourceId == sourceId }?.let { return Result.AlreadyConverted(it) }
        if (!source.isDirectory) return Result.Failed("the original world was not found")
        val files = try { source.walkTopDown().filter { it.isFile }.toList() } catch (e: Exception) { return Result.Failed("cannot read the original") }
        if (files.isEmpty()) return Result.Failed("the original world is empty")
        if (files.size > MAX_FILES) return Result.Failed("too many files")
        val srcBase = source.canonicalFile
        for (f in files) if (java.nio.file.Files.isSymbolicLink(f.toPath()) || !AtomicFiles.isInside(srcBase, f)) return Result.Failed("the original contains links; refusing to follow them")
        val total = files.sumOf { it.length() }
        if (total > MAX_BYTES) return Result.Failed("the world is too large")
        for (d in listOf(worldsDir, tmpDir, journalDir)) if (!d.exists() && !d.mkdirs()) return Result.Failed("cannot create storage folders")
        val free = space.freeBytes(root); val needed = total + total / 10 + 1024 * 1024        // copy + 10% slack + 1 MB for metadata
        if (free <= 0L) { if (total > UNKNOWN_SPACE_LIMIT) return Result.SpaceUnknown } else if (free < needed) return Result.InsufficientSpace(needed, free)

        val opId = "op-" + java.lang.Long.toString(now, 36) + "-" + (System.nanoTime() and 0xFFFF).toString(36)
        val worldId = "w-" + opId.removePrefix("op-")
        val tmp = File(tmpDir, opId)
        try {
            writeJournal(opId, "planned", JSONObject().put("kind", "copy").put("sourceId", sourceId).put("worldId", worldId).put("name", displayName.take(60)).put("bytes", total).put("files", files.size))
            writeJournal(opId, "copying", readJournal(File(journalDir, "$opId.json")))
            val manifest = StringBuilder(); var idx = 0
            for (f in files.sortedBy { it.path }) {
                hook.beforeFile(opId, idx++)
                val rel = f.relativeTo(srcBase).path.replace(File.separatorChar, '/')
                val dst = AtomicFiles.resolveInside(tmp, rel) ?: throw IOException("unsafe path in the original")
                val copied = AtomicFiles.copyHashing(f, dst)
                if (f.length() != dst.length()) throw IOException("size mismatch on copy")
                manifest.append(rel).append('\n').append(f.length()).append('\n').append(copied).append('\n')
            }
            val manifestSha = AtomicFiles.sha256(manifest.toString().toByteArray())
            writeJournal(opId, "verifying", readJournal(File(journalDir, "$opId.json"))!!.put("manifestSha", manifestSha).put("manifest", manifest.toString()))
            verify(tmp, manifest.toString())?.let { throw IOException(it) }
            // the original must still be what we read: no change during the copy
            val again = StringBuilder(); for (f in files.sortedBy { it.path }) again.append(f.relativeTo(srcBase).path.replace(File.separatorChar, '/')).append('\n').append(f.length()).append('\n').append(AtomicFiles.sha256(f)).append('\n')
            if (again.toString() != manifest.toString()) throw IOException("the original changed while copying; nothing was registered")
            writeJournal(opId, "registering", readJournal(File(journalDir, "$opId.json")))
            val target = File(worldsDir, worldId); if (target.exists()) throw IOException("destination already exists")
            if (!tmp.renameTo(target)) throw IOException("cannot move the verified copy into place")
            val list = worlds().toMutableList()
            val w = World(worldId, uniqueName(displayName.ifBlank { "PvP world" }.take(60), list), sourceId, now, total, files.size, manifestSha)
            list.add(w); saveRegistry(list)
            writeJournal(opId, "done", readJournal(File(journalDir, "$opId.json")))
            return Result.Created(w)
        } catch (e: Exception) {
            // roll back only what this operation created, inside our own folders; the original is untouched
            AtomicFiles.deleteTreeInside(tmpDir, tmp)
            try { writeJournal(opId, "rolledback", JSONObject().put("reason", (e.message ?: "error").take(120)).put("kind", "copy")) } catch (_: Exception) {}
            return Result.Failed(e.message ?: "conversion failed")
        }
    }

    /** Re-reads every file of [dir] and compares with the manifest text (path, size, sha256 per file). Returns an error text or null. */
    private fun verify(dir: File, manifest: String): String? {
        val lines = manifest.split('\n').filter { it.isNotEmpty() }; if (lines.size % 3 != 0) return "bad manifest"
        var i = 0; var count = 0
        while (i < lines.size) {
            val f = AtomicFiles.resolveInside(dir, lines[i]) ?: return "unsafe path"
            if (!f.isFile || f.length() != lines[i + 1].toLongOrNull()) return "missing or wrong size: ${lines[i]}"
            if (AtomicFiles.sha256(f) != lines[i + 2]) return "checksum mismatch: ${lines[i]}"
            i += 3; count++
        }
        val actual = dir.walkTopDown().count { it.isFile }; return if (actual != count) "unexpected extra files" else null
    }

    // ------------------------------------------------------------------------------------------ recovery after a crash, kill or restart
    data class Recovery(val rolledBack: Int, val completed: Int, val cleaned: Int)
    fun recover(): Recovery {
        var rb = 0; var done = 0; var cleaned = 0
        if (journalDir.isDirectory) for (jf in journalDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()) {
            val j = readJournal(jf) ?: continue; val state = j.optString("state"); val opId = j.optString("id")
            if (state == "done" || state == "rolledback" || !opId.startsWith("op-")) continue
            val tmp = File(tmpDir, opId); val worldId = j.optString("worldId")
            try {
                if ((state == "verifying" || state == "registering") && validId(worldId) && tmp.isDirectory && verify(tmp, j.optString("manifest")) == null) {
                    if (!worldsDir.exists()) worldsDir.mkdirs()     // a verified copy must never be thrown away just because worlds/ is missing
                    val target = File(worldsDir, worldId); val list = worlds().toMutableList()
                    if (!target.exists() && tmp.renameTo(target) ) {
                        if (list.none { it.sourceId == j.optString("sourceId") }) { list.add(World(worldId, uniqueName(j.optString("name", "PvP world"), list), j.optString("sourceId"), j.optLong("at"), j.optLong("bytes"), j.optInt("files"), j.optString("manifestSha"))); saveRegistry(list) }
                        writeJournal(opId, "done", j); done++; continue
                    }
                }
                AtomicFiles.deleteTreeInside(tmpDir, tmp); writeJournal(opId, "rolledback", JSONObject().put("reason", "recovered after interruption")); rb++
            } catch (_: Exception) { /* leave the journal; the next start tries again */ }
        }
        // orphaned temp folders (no journal): ours, safe to remove
        if (tmpDir.isDirectory) for (d in tmpDir.listFiles().orEmpty()) {
            val j = File(journalDir, d.name + ".json"); val st = readJournal(j)?.optString("state")
            if (st == null || st == "done" || st == "rolledback") { if (AtomicFiles.deleteTreeInside(tmpDir, d)) cleaned++ }
        }
        return Recovery(rb, done, cleaned)
    }

    // ------------------------------------------------------------------------------------------ rename / delete (copies only)
    fun rename(id: String, newName: String): Boolean {
        val n = newName.replace(Regex("[\\u0000-\\u001f<>]"), "").trim(); if (n.isEmpty() || n.length > 60 || !validId(id)) return false
        val list = worlds().toMutableList(); val i = list.indexOfFirst { it.id == id }; if (i < 0) return false
        list[i] = list[i].copy(name = uniqueName(n, list.filterIndexed { k, _ -> k != i })); saveRegistry(list); return true
    }
    /** Deletes a converted copy. Only registered ids inside worlds/ can be deleted; the original world cannot be reached from here. */
    fun delete(id: String): Boolean {
        if (!validId(id)) return false
        val list = worlds().toMutableList(); if (list.none { it.id == id }) return false
        val dir = File(worldsDir, id)
        if (!AtomicFiles.deleteTreeInside(worldsDir, dir)) return false
        list.removeAll { it.id == id }; saveRegistry(list); return true
    }
    fun usageBytes(): Long = AtomicFiles.treeBytes(worldsDir)
    fun tempBytes(): Long = AtomicFiles.treeBytes(tmpDir)
}
