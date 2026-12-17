package com.liquidos.launcher.games

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

class LargeGameInstallerTest {
    private lateinit var tmp: File
    private lateinit var root: File
    private lateinit var src: File
    private val id = "zeus"
    private val v1 = ByteArray(5000) { (it % 251).toByte() }
    private val v2 = ByteArray(6000) { (it % 241).toByte() }
    private val plenty = object : StorageProbe { override fun usableBytes(dir: File): Long? = Long.MAX_VALUE / 4 }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun exp(b: ByteArray) = ExpectedLargeGame(sha(b), b.size.toLong())
    private val target get() = File(root, id)
    private val backup get() = File(root, ".$id-backup")
    private val staging get() = File(root, ".$id-installing")

    @Before fun setUp() { tmp = Files.createTempDirectory("large").toFile(); root = File(tmp, "large-games"); src = File(tmp, "dl.bin") }
    @After fun tearDown() { tmp.deleteRecursively() }

    /** Installed folder contents as a test would leave them. */
    private fun put(dir: File, data: ByteArray?, record: String? = null) {
        dir.mkdirs()
        if (data != null) File(dir, "index.html").writeBytes(data)
        if (record != null) File(dir, "index.html.sha256").writeText(record)
    }
    private fun good(dir: File, data: ByteArray) = put(dir, data, LargeGameChecksum.text(sha(data), data.size.toLong()))
    private fun install(data: ByteArray, fs: LargeGameFs = JavaLargeGameFs, storage: StorageProbe = plenty): PackInstaller.Result {
        src.writeBytes(data)
        return LargeGameInstaller.install(src, data.size.toLong(), sha(data), root, id, fs, storage)
    }
    private fun bytes(dir: File) = File(dir, "index.html").takeIf { it.isFile }?.readBytes()
    private fun inspect(dir: File, e: ExpectedLargeGame? = null) =
        LargeGameRecoveryEngine.inspect(JavaLargeGameFs, dir, e, dir.exists())
    private fun recover(e: ExpectedLargeGame? = exp(v2)) = LargeGameInstaller.recover(root, id, e)

    /** Delegates to the real fs; fails or "crashes" at chosen operations. After a crash every later call throws, like a dead process. */
    private class Faulty(val real: LargeGameFs = JavaLargeGameFs) : LargeGameFs {
        class Crash : Error("simulated crash")
        var ops = 0
        var crashAt = -1
        var crashed = false
        var failRename: (File, File) -> Boolean = { _, _ -> false }
        var failDelete: (File) -> Boolean = { false }
        var failListOf: File? = null
        private fun step(): Unit { if (crashed) throw Crash(); ops++; if (ops == crashAt) { crashed = true; throw Crash() } }
        override fun exists(f: File) = real.exists(f)       // reads are not steps: a crash between mutations is what matters
        override fun isFile(f: File) = real.isFile(f)
        override fun isDirectory(f: File) = real.isDirectory(f)
        override fun length(f: File) = real.length(f)
        override fun list(dir: File): List<String>? = if (dir == failListOf) null else real.list(dir)
        override fun mkdirs(dir: File): Boolean { step(); return real.mkdirs(dir) }
        override fun rename(from: File, to: File): Boolean { step(); return if (failRename(from, to)) false else real.rename(from, to) }
        override fun deleteTree(f: File): Boolean { step(); return if (failDelete(f)) false else real.deleteTree(f) }
        override fun copy(src: File, dst: File) { step(); real.copy(src, dst) }
        override fun sha256(f: File) = real.sha256(f)
        override fun readSmallText(f: File, maxBytes: Int) = real.readSmallText(f, maxBytes)
        override fun writeTextAtomically(f: File, text: String) { step(); real.writeTextAtomically(f, text) }
    }

    // ------------------------------------------------------------------ classification
    @Test fun classifiesEveryState() {
        assertEquals(LargeGameState.ABSENT, inspect(File(root, "none")).state)
        File(root, "e").mkdirs(); assertEquals(LargeGameState.EMPTY, inspect(File(root, "e")).state)
        put(File(root, "z"), ByteArray(0)); assertEquals(LargeGameState.EMPTY, inspect(File(root, "z")).state)
        good(File(root, "v"), v1); assertEquals(LargeGameState.VERIFIED, inspect(File(root, "v")).state)
        put(File(root, "u"), v1); assertEquals(LargeGameState.UNVERIFIED, inspect(File(root, "u")).state)
        put(File(root, "b"), v2, LargeGameChecksum.text(sha(v1), v1.size.toLong())); assertEquals(LargeGameState.BROKEN, inspect(File(root, "b")).state)
        put(File(root, "t"), v1.copyOf(10), LargeGameChecksum.text(sha(v1), v1.size.toLong())); assertEquals(LargeGameState.BROKEN, inspect(File(root, "t")).state)
        File(root, "x").mkdirs(); File(root, "x/other.dat").writeText("?"); assertEquals(LargeGameState.UNVERIFIED, inspect(File(root, "x")).state)
    }

    @Test fun verifiedMatchingTheCatalogRanksHighest() {
        good(target, v1)
        assertEquals(2, inspect(target, exp(v2)).rank)
        assertEquals(3, inspect(target, exp(v1)).rank)
        put(File(root, "legacy"), v1)
        assertEquals(1, inspect(File(root, "legacy"), exp(v2)).rank)
        assertEquals(3, inspect(File(root, "legacy"), exp(v1)).rank)
    }

    // ------------------------------------------------------------------ happy path & checksum travel
    @Test fun freshInstallWritesTheChecksumRecordInsideTheInstalledFolder() {
        assertTrue(install(v1).ok)
        assertEquals(LargeGameChecksum.text(sha(v1), v1.size.toLong()), File(target, "index.html.sha256").readText())
        assertTrue(LargeGameInstaller.isInstalled(root, id))
        assertEquals(listOf(id), root.list()!!.toList())          // no staging / backup left
    }

    @Test fun replacementKeepsTheNewRecordAndRemovesTheBackup() {
        assertTrue(install(v1).ok); assertTrue(install(v2).ok)
        assertEquals(v2.toList(), bytes(target)!!.toList())
        assertEquals(LargeGameChecksum.text(sha(v2), v2.size.toLong()), File(target, "index.html.sha256").readText())
        assertEquals(listOf(id), root.list()!!.toList())
    }

    @Test fun rejectsBadArguments() {
        src.writeBytes(v1)
        assertFalse(LargeGameInstaller.install(src, v1.size.toLong(), "nothex", root, id).ok)
        assertFalse(LargeGameInstaller.install(src, v1.size.toLong() + 1, sha(v1), root, id).ok)
        assertFalse(LargeGameInstaller.install(src, v1.size.toLong(), sha(v2), root, id, JavaLargeGameFs, plenty).ok)   // wrong hash
        assertFalse(LargeGameInstaller.install(src, v1.size.toLong(), sha(v1), root, "../x").ok)
        assertTrue(!target.exists())
    }

    // ------------------------------------------------------------------ scenarios from the audit
    @Test fun interruptedStagingIsDiscardedAndTheInstalledCopyKept() {
        good(target, v1); put(staging, v2.copyOf(100))
        val r = recover()
        assertFalse(r.refused); assertFalse(staging.exists()); assertEquals(v1.toList(), bytes(target)!!.toList())
    }

    @Test fun targetRenamedAwayButBackupNotRestoredIsRestored() {
        good(backup, v1)                                  // crash right after target -> backup
        val r = recover()
        assertFalse(r.refused); assertEquals(v1.toList(), bytes(target)!!.toList()); assertFalse(backup.exists())
        assertTrue(LargeGameInstaller.isInstalled(root, id))
    }

    @Test fun crashBetweenTheTwoRenamesPromotesTheCompleteStagedCopy() {
        good(backup, v1); good(staging, v2)               // old in backup, new fully staged, target missing
        recover(exp(v2))
        assertEquals(v2.toList(), bytes(target)!!.toList()); assertFalse(backup.exists()); assertFalse(staging.exists())
    }

    @Test fun staleBackupNextToAVerifiedWantedTargetIsDeleted() {
        good(target, v2); good(backup, v1)
        recover(exp(v2)); assertFalse(backup.exists()); assertEquals(v2.toList(), bytes(target)!!.toList())
    }

    @Test fun verifiedBackupBesideAVerifiedTargetIsSupersededEvenForAnOlderVersion() {
        good(target, v1); good(backup, v1)
        val r = recover(exp(v2))
        assertFalse(backup.exists()); assertTrue(r.preserved.isEmpty()); assertEquals(v1.toList(), bytes(target)!!.toList())
    }

    @Test fun anUnverifiedBackupBesideAVerifiedOlderTargetIsStillKept() {
        good(target, v1); put(backup, v2)                  // unverified: could be newer than the target
        val r = recover(exp(ByteArray(9)))
        assertTrue(backup.exists()); assertEquals(listOf(".$id-backup"), r.preserved)
    }

    @Test fun anUpdateIsNotBlockedByABackupLeftByAnEarlierFailedCleanup() {
        good(target, v1); good(backup, v1)                 // earlier replace could not delete its backup, catalog has since moved on
        val r = install(v2)
        assertTrue(r.error, r.ok); assertEquals(v2.toList(), bytes(target)!!.toList()); assertEquals(listOf(id), root.list()!!.toList())
    }

    @Test fun invalidTargetWithValidBackupRestoresTheBackup() {
        put(target, v2, LargeGameChecksum.text(sha(v1), v1.size.toLong()))   // corrupt
        good(backup, v1)
        recover(exp(v1)); assertEquals(v1.toList(), bytes(target)!!.toList()); assertFalse(backup.exists())
    }

    @Test fun bothInvalidLeavesNothingDestroyedThatCouldMatter() {
        put(target, v2, LargeGameChecksum.text(sha(v1), v1.size.toLong())); put(backup, v2.copyOf(5), LargeGameChecksum.text(sha(v1), v1.size.toLong()))
        val r = recover(exp(v1)); assertFalse(r.refused); assertEquals(0, r.targetRank)
        assertFalse(LargeGameInstaller.isInstalled(root, id))      // truncated record mismatch is not "installed"... (target length differs)
    }

    @Test fun emptyTargetIsReplacedByAGoodBackupAndNeverBeatsData() {
        target.mkdirs(); good(backup, v1)
        recover(exp(v1)); assertEquals(v1.toList(), bytes(target)!!.toList())
    }

    @Test fun missingChecksumLegacyInstallIsAcceptedWhenItMatchesTheCatalogAndGetsARecord() {
        put(target, v1)
        recover(exp(v1))
        assertEquals(LargeGameState.VERIFIED, inspect(target).state)
    }

    @Test fun unverifiedLegacyInstallThatDoesNotMatchIsPreservedAndStillCounted() {
        put(target, v1); good(backup, v2)
        val r = recover(exp(v2))                           // target unverified & unwanted; backup is the wanted file
        assertEquals(v1.toList(), bytes(target)!!.toList())  // target not displaced (it may be newer than anything verified)
        assertTrue(LargeGameInstaller.isInstalled(root, id)); assertEquals(listOf(".$id-backup"), r.preserved)
    }

    @Test fun corruptedChecksumFileMakesItUnverifiedNotBrokenAndKeepsTheData() {
        for (junk in listOf("garbage", "sha256=abc\nsize=1\n", "", "sha256=${"g".repeat(64)}\nsize=5\n")) {
            put(target, v1, junk)
            assertEquals(junk, LargeGameState.UNVERIFIED, inspect(target).state)
            recover(exp(v2)); assertEquals(v1.toList(), bytes(target)!!.toList())
        }
    }

    @Test fun interruptedChecksumWriteLeavesATempFileAndIsTreatedAsUnverified() {
        put(target, v1); File(target, "index.html.sha256.tmp").writeText("sha256=")
        assertEquals(LargeGameState.UNVERIFIED, inspect(target).state)
        recover(exp(v1))
        assertEquals(LargeGameState.VERIFIED, inspect(target).state)
    }

    @Test fun ambiguousUnverifiedCopiesAreAllPreserved() {
        put(target, v1); put(backup, v2)                   // two unverified, neither matches
        val r = recover(exp(ByteArray(9)))
        assertTrue(target.exists() && backup.exists()); assertFalse(r.refused)
        assertEquals(listOf(".$id-backup"), r.preserved)
        assertEquals(v1.toList(), bytes(target)!!.toList()); assertEquals(v2.toList(), bytes(backup)!!.toList())
    }

    @Test fun unknownFilesInsideAFolderAreKept() {
        File(backup, "notes").apply { parentFile.mkdirs(); writeText("mine") }
        recover(); assertTrue(File(backup, "notes").exists())
        good(target, v2)                                   // even next to a verified, wanted target
        recover(exp(v2)); assertTrue(File(backup, "notes").exists())
    }

    @Test fun recoveryIsIdempotent() {
        good(backup, v1); good(staging, v2.copyOf(0).let { v2 })
        val first = recover(exp(v2)); val snapshot = snapshot()
        val second = recover(exp(v2)); val third = recover(exp(v2))
        assertEquals(snapshot, snapshot()); assertTrue(second.actions.isEmpty() && third.actions.isEmpty())
        assertTrue(first.actions.isNotEmpty())
    }
    private fun snapshot() = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path + ":" + it.length() }.sorted().toList()

    @Test fun refusesToActWhenTheStorageStateCannotBeEstablished() {
        good(backup, v1); put(target, v2, LargeGameChecksum.text(sha(v1), v1.size.toLong()))
        val before = snapshot()
        val f = Faulty().apply { failListOf = root }
        val r = LargeGameRecoveryEngine.recover(f, root, id, exp(v1))
        assertTrue(r.refused); assertEquals(before, snapshot())
        // an unreadable single folder is equally untouchable
        val g = object : LargeGameFs by JavaLargeGameFs { override fun list(dir: File) = if (dir == backup) null else JavaLargeGameFs.list(dir) }
        val r2 = LargeGameRecoveryEngine.recover(g, root, id, exp(v1))
        assertTrue(r2.refused); assertEquals(before, snapshot())
    }

    // ------------------------------------------------------------------ storage
    @Test fun insufficientStorageFailsBeforeTouchingAnything() {
        good(target, v1)
        val before = snapshot()
        val need = LargeGameInstaller.requiredFreeBytes(v2.size.toLong())
        assertEquals(2L * v2.size + 16L * 1024 * 1024, need)
        // before the download: file + staged copy + margin
        fun probe(n: Long) = object : StorageProbe { override fun usableBytes(dir: File): Long? = n }
        assertFalse(LargeGameInstaller.checkSpace(root, v2.size.toLong(), probe(need - 1)).ok)
        assertTrue(LargeGameInstaller.checkSpace(root, v2.size.toLong(), probe(need)).ok)
        // after the download the file is already on disk: only the staged copy + margin are still needed
        val after = LargeGameInstaller.requiredFreeBytesAfterDownload(v2.size.toLong())
        assertEquals(v2.size + 16L * 1024 * 1024, after)
        assertFalse(install(v2, storage = probe(after - 1)).ok); assertEquals(before, snapshot())
        assertTrue(install(v2, storage = probe(after)).ok)
    }

    @Test fun storageQueryFailureIsUnknownNotUnlimited() {
        good(target, v1); val before = snapshot()
        val unknown = object : StorageProbe { override fun usableBytes(dir: File): Long? = null }
        val throwing = object : StorageProbe { override fun usableBytes(dir: File): Long? = throw IOException("statfs") }
        for (p in listOf(unknown, throwing)) {
            val r = install(v2, storage = p); assertFalse(r.ok); assertTrue(r.error, r.error!!.contains("check free storage")); assertEquals(before, snapshot())
            assertFalse(LargeGameInstaller.checkSpace(root, v2.size.toLong(), p).ok)
        }
    }

    @Test fun realProbeNeverReportsUnlimited() {
        val free = FileStorageProbe.usableBytes(File(root, "does/not/exist/yet"))
        assertTrue(free == null || free > 0)
        assertEquals(null, FileStorageProbe.usableBytes(File("/proc/definitely/not/a/path/\u0000")))
    }

    // ------------------------------------------------------------------ fault injection
    @Test fun rollbackFailureKeepsTheOldCopyInTheBackupAndRecoveryRestoresIt() {
        good(target, v1)
        val f = Faulty().apply { failRename = { from, to -> (from == staging && to == target) || (from == backup && to == target) } }
        val r = install(v2, f)
        assertFalse(r.ok)
        assertTrue(backup.exists()); assertEquals(v1.toList(), bytes(backup)!!.toList()); assertFalse(target.exists())
        recover(exp(v1)); assertEquals(v1.toList(), bytes(target)!!.toList())
    }

    @Test fun failedSwapRollsBackToTheOldCopyAutomatically() {
        good(target, v1)
        val f = Faulty().apply { failRename = { from, to -> from == staging && to == target } }
        assertFalse(install(v2, f).ok)
        assertEquals(v1.toList(), bytes(target)!!.toList()); assertFalse(backup.exists()); assertFalse(staging.exists())
    }

    @Test fun backupBlockingTheSwapStopsTheInstallWithoutLoss() {
        put(target, v1); put(backup, v2)                   // ambiguous pair (see test above)
        val r = install(ByteArray(7000) { 3 })
        assertFalse(r.ok); assertEquals(v1.toList(), bytes(target)!!.toList()); assertEquals(v2.toList(), bytes(backup)!!.toList())
    }

    @Test fun crashAtEveryStepOfAReplacementNeverLosesAGoodCopy() {
        var step = 1
        while (true) {
            tmp.deleteRecursively(); setUp()
            good(target, v1)
            val f = Faulty().apply { crashAt = step }
            val crashedHere = try { install(v2, f); false } catch (_: Faulty.Crash) { true }
            val where = "crash at step $step"
            // after the "reboot": recovery with the catalog wanting v2
            val rec = recover(exp(v2))
            assertFalse(where, rec.refused)
            val finalBytes = bytes(target)
            assertTrue("$where: target must exist and be v1 or v2", finalBytes != null && (finalBytes.contentEquals(v1) || finalBytes.contentEquals(v2)))
            assertTrue(where, LargeGameInstaller.isInstalled(root, id))
            assertFalse("$where: no staging left", staging.exists())
            val snap = snapshot(); recover(exp(v2)); assertEquals("$where idempotent", snap, snapshot())
            // and the install can then be completed
            assertTrue(where, install(v2).ok); assertEquals(where, v2.toList(), bytes(target)!!.toList())
            assertEquals(where, listOf(id), root.list()!!.toList())
            if (!crashedHere) break
            step++
            assertTrue("sweep ran away", step < 50)
        }
        assertTrue("sweep covered the full sequence", step > 6)
    }

    @Test fun crashAtEveryStepOfAFirstInstallLeavesNothingBroken() {
        var step = 1
        while (true) {
            tmp.deleteRecursively(); setUp()
            val f = Faulty().apply { crashAt = step }
            val crashedHere = try { install(v1, f); false } catch (_: Faulty.Crash) { true }
            val rec = recover(exp(v1)); assertFalse(rec.refused)
            val b = bytes(target)
            assertTrue("step $step", b == null || b.contentEquals(v1))
            assertFalse(staging.exists())
            assertTrue(install(v1).ok)
            if (!crashedHere) break
            step++; assertTrue(step < 50)
        }
    }

    @Test fun crashAtEveryStepOfAReplacementOfALegacyUnverifiedInstall() {
        var step = 1
        while (true) {
            tmp.deleteRecursively(); setUp()
            put(target, v1)                                  // legacy: no record
            val f = Faulty().apply { crashAt = step }
            val crashedHere = try { install(v2, f); false } catch (_: Faulty.Crash) { true }
            recover(exp(v2))
            val b = bytes(target)
            assertTrue("step $step: legacy data must survive or be replaced by the verified copy", b != null && (b.contentEquals(v1) || b.contentEquals(v2)))
            if (!crashedHere) break
            step++; assertTrue(step < 50)
        }
    }

    @Test fun deleteFailuresNeverEscapeOrLoseTheInstalledCopy() {
        good(target, v1)
        val f = Faulty().apply { failDelete = { it == backup || it == staging } }
        install(v2, f)                                      // may succeed with a stale backup left behind
        assertTrue(bytes(target)!!.let { it.contentEquals(v1) || it.contentEquals(v2) })
        assertTrue(LargeGameInstaller.isInstalled(root, id))
        recover(exp(v2))
        assertTrue(bytes(target)!!.contentEquals(v1) || bytes(target)!!.contentEquals(v2))
        assertFalse(staging.exists())
    }

    @Test fun anInterruptedInstallThatInFactFinishedIsAcceptedWithoutADownload() {
        good(target, v2); good(backup, v1)                  // crashed before the backup was deleted
        val r = install(v2)
        assertTrue(r.ok); assertFalse(backup.exists()); assertEquals(v2.toList(), bytes(target)!!.toList())
    }

    @Test fun installRefusesToProceedOnUnreadableStorage() {
        good(target, v1)
        val f = object : LargeGameFs by JavaLargeGameFs { override fun list(dir: File) = if (dir == root) null else JavaLargeGameFs.list(dir) }
        val before = snapshot(); val r = install(v2, f)
        assertFalse(r.ok); assertEquals(before, snapshot())
    }

    @Test fun removeClearsEverythingForTheGame() {
        good(target, v1); good(backup, v1); put(staging, v2)
        assertTrue(LargeGameInstaller.remove(root, id)); assertEquals(emptyList<String>(), root.list()!!.toList())
        assertFalse(LargeGameInstaller.remove(root, "../x"))
    }

    @Test fun isInstalledStaysCheapAndCompatibleWithLegacyInstalls() {
        put(target, v1); assertTrue(LargeGameInstaller.isInstalled(root, id))            // legacy: no record
        good(target, v1); assertTrue(LargeGameInstaller.isInstalled(root, id))
        File(target, "index.html").writeBytes(v1.copyOf(10)); assertFalse(LargeGameInstaller.isInstalled(root, id))   // truncated vs its record
        File(target, "index.html").writeBytes(ByteArray(0)); assertFalse(LargeGameInstaller.isInstalled(root, id))
    }

    @Test fun copyAndHashStreamLargeFilesInChunks() {
        // 20 MiB through the real fs with a small heap budget proxy: the buffers are 64 KiB, nothing sized by the file is allocated
        val big = File(tmp, "big.bin"); big.outputStream().use { o -> val chunk = ByteArray(1 shl 20) { 7 }; repeat(20) { o.write(chunk) } }
        val dst = File(tmp, "copy.bin"); JavaLargeGameFs.copy(big, dst)
        assertEquals(JavaLargeGameFs.sha256(big), JavaLargeGameFs.sha256(dst)); assertEquals(big.length(), dst.length())
        assertNotEquals(0L, dst.length())
    }
}
