package com.liquidos.launcher.games.pvp

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PvpWorldStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val plenty = SpaceProbe { 10L * 1024 * 1024 * 1024 }

    private fun root() = File(tmp.root, "pvp").also { it.mkdirs() }
    /** A fake original world with a few files (nested folders, a binary file, an empty file). */
    private fun original(name: String = "orig", extra: Map<String, ByteArray> = emptyMap()): File {
        val d = tmp.newFolder(name)
        val files = mapOf("level.dat" to "LEVEL".toByteArray(), "region/r.0.0.mca" to ByteArray(70_000) { (it % 251).toByte() },
            "playerdata/p.dat" to ByteArray(0), "DIM-1/data/x.dat" to "x".toByteArray()) + extra
        files.forEach { (p, b) -> File(d, p).apply { parentFile.mkdirs() }.writeBytes(b) }
        return d
    }
    private fun snapshot(dir: File): Map<String, String> = dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to AtomicFiles.sha256(it) }
    private fun newStore(root: File, space: SpaceProbe = plenty, hook: PvpWorldStore.IoHook = PvpWorldStore.IoHook.NONE) = PvpWorldStore(root, space, hook)

    // ------------------------------------------------------------------ the happy path: copy-first
    @Test fun convertMakesAVerifiedCopyAndNeverTouchesTheOriginal() {
        val src = original(); val before = snapshot(src); val mtimes = src.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() }
        val store = newStore(root())
        val r = store.convert(src, "my-world", "Cool World")
        assertTrue(r.toString(), r is PvpWorldStore.Result.Created); val w = (r as PvpWorldStore.Result.Created).world
        assertEquals("Cool World", w.name); assertEquals(4, w.files); assertEquals(before.size, w.files)
        assertEquals(snapshot(File(store.root, "worlds/${w.id}")), before)                         // identical bytes
        assertEquals(before, snapshot(src)); assertEquals(mtimes, src.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() })
        assertEquals(listOf(w), store.worlds()); assertEquals(w.bytes, store.usageBytes()); assertEquals(0L, store.tempBytes())
    }
    @Test fun theRegistryIsPersistedAndReadableByANewStoreInstance() {
        val root = root(); val w = (newStore(root).convert(original(), "w1", "A") as PvpWorldStore.Result.Created).world
        assertEquals(listOf(w), newStore(root).worlds())
        assertFalse(File(root, ".worlds.json.tmp").exists())
    }
    @Test fun convertingTheSameSourceTwiceIsIdempotent() {
        val store = newStore(root()); val src = original()
        val a = (store.convert(src, "same", "A") as PvpWorldStore.Result.Created).world
        val b = store.convert(src, "same", "A")
        assertTrue(b is PvpWorldStore.Result.AlreadyConverted); assertEquals(a, (b as PvpWorldStore.Result.AlreadyConverted).world)
        assertEquals(1, store.worlds().size); assertEquals(1, File(store.root, "worlds").list()!!.size)
    }
    @Test fun duplicateNamesAreMadeUnique() {
        val store = newStore(root())
        val a = (store.convert(original("o1"), "s1", "Arena") as PvpWorldStore.Result.Created).world
        val b = (store.convert(original("o2"), "s2", "Arena") as PvpWorldStore.Result.Created).world
        val c = (store.convert(original("o3"), "s3", "Arena") as PvpWorldStore.Result.Created).world
        assertEquals(listOf("Arena", "Arena (2)", "Arena (3)"), listOf(a.name, b.name, c.name))
        assertEquals(3, store.worlds().map { it.id }.toSet().size)
    }
    @Test fun aBlankNameGetsADefaultAndALongNameIsCut() {
        val store = newStore(root())
        assertEquals("PvP world", ((store.convert(original("o1"), "s1", "   ") as PvpWorldStore.Result.Created).world.name))
        assertEquals(60, ((store.convert(original("o2"), "s2", "x".repeat(200)) as PvpWorldStore.Result.Created).world.name.length))
    }

    // ------------------------------------------------------------------ refusals
    @Test fun badSourceIdsAreRefused() {
        val store = newStore(root())
        for (bad in listOf("", "Has Space", "UPPER", "../escape", "a/b", "x".repeat(41))) {
            val r = store.convert(original("o" + bad.hashCode()), bad, "n"); assertTrue("'$bad' -> $r", r is PvpWorldStore.Result.Failed)
        }
        assertEquals(0, store.worlds().size)
    }
    @Test fun aMissingOrEmptyOriginalIsRefused() {
        val store = newStore(root())
        assertTrue(store.convert(File(tmp.root, "nope"), "s1", "n") is PvpWorldStore.Result.Failed)
        assertTrue(store.convert(tmp.newFolder("empty"), "s2", "n") is PvpWorldStore.Result.Failed)
        assertEquals(0, store.worlds().size)
    }
    @Test fun anOriginalContainingALinkIsRefusedAndNothingIsRegistered() {
        val src = original(); val secret = tmp.newFolder("secret"); File(secret, "pw.txt").writeText("pw")
        assumeTrue("symlinks supported", try { Files.createSymbolicLink(File(src, "evil.txt").toPath(), File(secret, "pw.txt").toPath()); true } catch (e: Exception) { false })
        val store = newStore(root()); val r = store.convert(src, "linky", "n")
        assertTrue(r.toString(), r is PvpWorldStore.Result.Failed); assertEquals(0, store.worlds().size); assertEquals(0L, store.usageBytes() + store.tempBytes())
    }

    // ------------------------------------------------------------------ disk space (ENOSPC simulation)
    @Test fun aFullDiskIsDetectedBeforeAnythingIsCopied() {
        val src = original(); val before = snapshot(src); val total = before.keys.sumOf { File(src, it).length() }
        val store = newStore(root(), SpaceProbe { total / 2 })
        val r = store.convert(src, "s", "n")
        assertTrue(r.toString(), r is PvpWorldStore.Result.InsufficientSpace); r as PvpWorldStore.Result.InsufficientSpace
        assertTrue(r.needed > total); assertEquals(total / 2, r.free)
        assertEquals(0, store.worlds().size); assertEquals(0L, store.usageBytes()); assertEquals(0L, store.tempBytes()); assertEquals(before, snapshot(src))
    }
    @Test fun spaceJustBelowTheMarginIsRefusedAndJustAboveIsAccepted() {
        val src = original(); val total = snapshot(src).keys.sumOf { File(src, it).length() }; val needed = total + total / 10 + 1024 * 1024
        assertTrue(newStore(root(), SpaceProbe { needed - 1 }).convert(src, "s1", "n") is PvpWorldStore.Result.InsufficientSpace)
        assertTrue(newStore(File(tmp.root, "pvp2"), SpaceProbe { needed }).convert(src, "s1", "n") is PvpWorldStore.Result.Created)
    }
    @Test fun unknownFreeSpaceIsOnlyAcceptedForTinyWorlds() {
        val unknown = SpaceProbe { 0L }
        val small = tmp.newFolder("small"); File(small, "a").writeBytes(ByteArray(1000))
        assertTrue(newStore(root(), unknown).convert(small, "small", "n") is PvpWorldStore.Result.Created)
        val big = tmp.newFolder("big"); File(big, "a").writeBytes(ByteArray((PvpWorldStore.UNKNOWN_SPACE_LIMIT + 1).toInt()))
        assertEquals(PvpWorldStore.Result.SpaceUnknown, newStore(File(tmp.root, "pvp3"), unknown).convert(big, "big", "n"))
    }

    // ------------------------------------------------------------------ interruption, rollback and recovery
    @Test fun anErrorMidCopyRollsBackAndLeavesNoPartialWorld() {
        val src = original(); val before = snapshot(src)
        val store = newStore(root(), hook = PvpWorldStore.IoHook { _, i -> if (i == 2) throw java.io.IOException("disk error") })
        val r = store.convert(src, "s", "n")
        assertTrue(r.toString(), r is PvpWorldStore.Result.Failed); assertEquals(0, store.worlds().size)
        assertEquals(0L, store.usageBytes()); assertEquals(0L, store.tempBytes()); assertEquals(before, snapshot(src))
        assertTrue(File(store.root, "journal").listFiles()!!.all { it.readText().contains("rolledback") })
    }
    @Test fun aProcessKilledMidCopyIsRecoveredOnTheNextStart() {
        val src = original(); val before = snapshot(src); val root = root()
        val dying = newStore(root, hook = PvpWorldStore.IoHook { _, i -> if (i == 2) throw Error("simulated: process killed") })
        try { dying.convert(src, "s", "n"); fail("the simulated crash must escape") } catch (e: Error) { assertEquals("simulated: process killed", e.message) }
        assertTrue("a half-copy is left behind", newStore(root).tempBytes() > 0L)
        val rec = newStore(root).recover()
        assertEquals(1, rec.rolledBack); assertEquals(0, rec.completed)
        val after = newStore(root); assertEquals(0L, after.tempBytes()); assertEquals(0, after.worlds().size); assertEquals(before, snapshot(src))
        assertEquals(PvpWorldStore.Recovery(0, 0, 0), newStore(root).recover())                     // nothing left to do: recovery is idempotent
    }
    @Test fun aKillBetweenVerifyingAndRegisteringIsCompletedNotLost() {
        val src = original(); val before = snapshot(src); val root = root()
        // reproduce the exact on-disk state of a process that died right after the verified copy was complete (journal state "verifying")
        val opId = "op-crash-1"; val tmpWorld = File(root, "tmp/$opId"); val manifest = StringBuilder()
        for (f in src.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
            val rel = f.relativeTo(src).path; AtomicFiles.copyHashing(f, File(tmpWorld, rel)); manifest.append(rel).append('\n').append(f.length()).append('\n').append(AtomicFiles.sha256(f)).append('\n')
        }
        File(root, "journal").mkdirs()
        AtomicFiles.writeAtomic(File(root, "journal/$opId.json"), org.json.JSONObject().put("id", opId).put("state", "verifying").put("kind", "copy").put("sourceId", "crashed").put("worldId", "w-crash-1").put("name", "Recovered").put("bytes", 1).put("files", before.size).put("manifest", manifest.toString()).put("manifestSha", "x").put("at", 1L).toString().toByteArray())
        val rec = newStore(root).recover()
        assertEquals(1, rec.completed); assertEquals(0, rec.rolledBack)
        val store = newStore(root); val w = store.worlds().single()
        assertEquals("w-crash-1", w.id); assertEquals("Recovered", w.name); assertEquals(before, snapshot(File(root, "worlds/w-crash-1"))); assertEquals(0L, store.tempBytes())
    }
    @Test fun aCorruptedCopyIsNeverPromotedDuringRecovery() {
        val src = original(); val root = root()
        val opId = "op-crash-2"; val tmpWorld = File(root, "tmp/$opId"); val manifest = StringBuilder()
        for (f in src.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
            val rel = f.relativeTo(src).path; AtomicFiles.copyHashing(f, File(tmpWorld, rel)); manifest.append(rel).append('\n').append(f.length()).append('\n').append(AtomicFiles.sha256(f)).append('\n')
        }
        File(tmpWorld, "level.dat").writeText("LEVEX")                                              // same size, different bytes: only the checksum can tell
        File(root, "journal").mkdirs()
        AtomicFiles.writeAtomic(File(root, "journal/$opId.json"), org.json.JSONObject().put("id", opId).put("state", "registering").put("sourceId", "bad").put("worldId", "w-crash-2").put("name", "n").put("manifest", manifest.toString()).toString().toByteArray())
        val rec = newStore(root).recover()
        assertEquals(1, rec.rolledBack); assertEquals(0, rec.completed); assertEquals(0, newStore(root).worlds().size); assertFalse(File(root, "worlds/w-crash-2").exists())
    }
    @Test fun anOrphanedTempFolderWithoutAJournalIsCleanedUp() {
        val root = root(); File(root, "tmp/orphan-1").apply { mkdirs() }; File(root, "tmp/orphan-1/junk").writeText("x")
        val rec = newStore(root).recover(); assertEquals(1, rec.cleaned); assertFalse(File(root, "tmp/orphan-1").exists())
    }
    @Test fun theOriginalChangingDuringTheCopyAbortsWithoutRegistering() {
        val src = original(); val store = newStore(root(), hook = PvpWorldStore.IoHook { _, i -> if (i == 1) File(src, "DIM-1/data/x.dat").writeText("CHANGED") })
        val r = store.convert(src, "s", "n")
        assertTrue(r.toString(), r is PvpWorldStore.Result.Failed); assertTrue((r as PvpWorldStore.Result.Failed).reason.contains("changed"))
        assertEquals(0, store.worlds().size); assertEquals(0L, store.usageBytes())
    }

    // ------------------------------------------------------------------ rename and delete
    @Test fun renameChangesOnlyTheRegistryAndKeepsNamesUnique() {
        val store = newStore(root()); val a = (store.convert(original("o1"), "s1", "One") as PvpWorldStore.Result.Created).world
        store.convert(original("o2"), "s2", "Two")
        assertTrue(store.rename(a.id, "  Renamed  ")); assertEquals("Renamed", store.worlds().first { it.id == a.id }.name)
        assertTrue(store.rename(a.id, "Two")); assertEquals("Two (2)", store.worlds().first { it.id == a.id }.name)
        assertTrue(store.rename(a.id, "Bad<name>\u0001")); assertEquals("Badname", store.worlds().first { it.id == a.id }.name)
    }
    @Test fun renameRefusesBlankLongAndUnknownOrMalformedIds() {
        val store = newStore(root()); val a = (store.convert(original(), "s1", "One") as PvpWorldStore.Result.Created).world
        assertFalse(store.rename(a.id, "   ")); assertFalse(store.rename(a.id, "x".repeat(61))); assertFalse(store.rename("w-unknown", "n")); assertFalse(store.rename("../x", "n"))
        assertEquals("One", store.worlds().single().name)
    }
    @Test fun deleteRemovesTheCopyAndTheRegistryEntryButNotTheOriginal() {
        val src = original(); val before = snapshot(src); val store = newStore(root())
        val w = (store.convert(src, "s1", "n") as PvpWorldStore.Result.Created).world
        assertTrue(store.delete(w.id)); assertEquals(0, store.worlds().size); assertFalse(File(store.root, "worlds/${w.id}").exists()); assertEquals(before, snapshot(src))
    }
    @Test fun deleteRefusesUnknownAndMaliciousIds() {
        val root = root(); val store = newStore(root); store.convert(original(), "s1", "n")
        val victim = File(tmp.root, "victim").apply { mkdirs() }; File(victim, "f").writeText("keep")
        for (bad in listOf("w-unknown", "../victim", "..", "", "/")) assertFalse("'$bad'", store.delete(bad))
        assertTrue(File(victim, "f").exists()); assertEquals(1, store.worlds().size)
    }

    // ------------------------------------------------------------------ a damaged registry never crashes the app
    @Test fun aCorruptOrOversizedRegistryReadsAsEmpty() {
        val root = root(); val reg = File(root, "worlds.json"); val store = newStore(root)
        reg.writeText("not json at all {{{"); assertEquals(0, store.worlds().size)
        reg.writeText("{\"a\":1}"); assertEquals(0, store.worlds().size)
        reg.writeBytes(ByteArray(5 * 1024 * 1024) { '['.code.toByte() }); assertEquals(0, store.worlds().size)
    }
    @Test fun registryEntriesWithInvalidIdsAreSkipped() {
        val root = root(); File(root, "worlds.json").writeText("[{\"id\":\"../evil\",\"name\":\"x\"},{\"id\":\"ok-1\",\"name\":\"fine\",\"sourceId\":\"s\",\"createdAt\":1,\"bytes\":2,\"files\":3,\"manifestSha\":\"m\"},5,null]")
        val w = newStore(root).worlds(); assertEquals(1, w.size); assertEquals("ok-1", w[0].id); assertNull(w.firstOrNull { it.id.contains("..") })
    }
}
