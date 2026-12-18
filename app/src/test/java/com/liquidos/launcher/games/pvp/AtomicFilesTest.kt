package com.liquidos.launcher.games.pvp

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun link(from: File, to: File): Boolean = try { Files.createSymbolicLink(from.toPath(), to.toPath()); true } catch (e: Exception) { false }

    // ------------------------------------------------------------------ writeAtomic
    @Test fun writeAtomicCreatesAndReplacesAFileWithoutLeavingTempFiles() {
        val dir = tmp.newFolder("d"); val f = File(dir, "a.json")
        AtomicFiles.writeAtomic(f, "one".toByteArray()); assertEquals("one", f.readText())
        AtomicFiles.writeAtomic(f, "two-two".toByteArray()); assertEquals("two-two", f.readText())
        assertEquals(listOf("a.json"), dir.list()!!.toList())          // no .a.json.tmp / .old left behind
    }
    @Test fun writeAtomicCreatesMissingParentFolders() {
        val f = File(tmp.root, "x/y/z/file.bin"); AtomicFiles.writeAtomic(f, byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), f.readBytes())
    }
    @Test fun aStaleTempFromACrashDoesNotCorruptTheRealFile() {
        val dir = tmp.newFolder("d"); val f = File(dir, "reg.json"); f.writeText("GOOD")
        File(dir, ".reg.json.tmp").writeText("half-writ")                // a crash left a partial temp next to the good file
        assertEquals("GOOD", f.readText())                               // readers only ever look at the real name
        AtomicFiles.writeAtomic(f, "NEW".toByteArray()); assertEquals("NEW", f.readText())
    }

    // ------------------------------------------------------------------ hashing and copying
    @Test fun sha256MatchesTheKnownVectorForBytesAndFiles() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(abc, AtomicFiles.sha256("abc".toByteArray()))
        val f = tmp.newFile("abc.txt"); f.writeText("abc"); assertEquals(abc, AtomicFiles.sha256(f))
    }
    @Test fun copyHashingStreamsLargeFilesAndReturnsTheHashOfWhatWasWritten() {
        val src = tmp.newFile("big.bin"); val data = ByteArray(3 * AtomicFiles.BUFFER + 123) { (it * 31).toByte() }; src.writeBytes(data)
        val dst = File(tmp.root, "out/sub/big.bin")
        val h = AtomicFiles.copyHashing(src, dst)
        assertArrayEquals(data, dst.readBytes()); assertEquals(AtomicFiles.sha256(src), h); assertEquals(AtomicFiles.sha256(dst), h)
    }
    @Test fun copyHashingOfAnEmptyFileWorks() {
        val src = tmp.newFile("empty"); val dst = File(tmp.root, "e2")
        assertEquals(AtomicFiles.sha256(ByteArray(0)), AtomicFiles.copyHashing(src, dst)); assertEquals(0L, dst.length())
    }

    // ------------------------------------------------------------------ path containment
    @Test fun resolveInsideAcceptsPlainRelativePaths() {
        val root = tmp.newFolder("root")
        val f = AtomicFiles.resolveInside(root, "region/r.0.0.mca"); assertNotNull(f)
        assertTrue(f!!.path.startsWith(root.canonicalPath + File.separator))
    }
    @Test fun resolveInsideRefusesEverythingThatEscapes() {
        val root = tmp.newFolder("root")
        for (bad in listOf("", "/etc/passwd", "\\windows", "..", "../x", "a/../../x", "a\\..\\..\\x", "a/..", "x\u0000y")) assertNull("should refuse '$bad'", AtomicFiles.resolveInside(root, bad))
    }
    @Test fun resolveInsideRefusesASymlinkThatLeavesTheTree() {
        val root = tmp.newFolder("root"); val outside = tmp.newFolder("outside"); File(outside, "secret.txt").writeText("s")
        assumeTrue("symlinks supported", link(File(root, "evil"), outside))
        assertNull(AtomicFiles.resolveInside(root, "evil/secret.txt"))
    }
    @Test fun isInsideTellsInsideFromOutside() {
        val root = tmp.newFolder("root"); val inner = File(root, "a/b").apply { mkdirs() }; val other = tmp.newFolder("other")
        assertTrue(AtomicFiles.isInside(root, inner)); assertTrue(AtomicFiles.isInside(root, root)); assertFalse(AtomicFiles.isInside(root, other))
        assertFalse(AtomicFiles.isInside(root, File(tmp.root, "root-sibling")))   // "root-sibling" shares a prefix with "root" but is not inside it
    }

    // ------------------------------------------------------------------ guarded delete
    @Test fun deleteTreeInsideRemovesASubtreeUnderTheRoot() {
        val root = tmp.newFolder("root"); val t = File(root, "w/x").apply { mkdirs() }; File(t, "f").writeText("1"); File(t, "g/h").apply { parentFile.mkdirs() }.writeText("2")
        assertTrue(AtomicFiles.deleteTreeInside(root, File(root, "w"))); assertFalse(File(root, "w").exists()); assertTrue(root.exists())
    }
    @Test fun deleteTreeInsideRefusesTargetsOutsideTheRootAndTheRootItself() {
        val root = tmp.newFolder("root"); val other = tmp.newFolder("other"); File(other, "keep").writeText("k")
        assertFalse(AtomicFiles.deleteTreeInside(root, other)); assertTrue(File(other, "keep").exists())
        assertFalse(AtomicFiles.deleteTreeInside(root, root)); assertTrue(root.exists())
        assertFalse(AtomicFiles.deleteTreeInside(root, File(root, "../other"))); assertTrue(File(other, "keep").exists())
    }
    @Test fun deleteTreeInsideNeverFollowsASymlinkIntoTheOriginal() {
        val root = tmp.newFolder("root"); val original = tmp.newFolder("original"); File(original, "world.dat").writeText("precious")
        val inside = File(root, "copy").apply { mkdirs() }
        assumeTrue("symlinks supported", link(File(inside, "link"), original))
        assertTrue(AtomicFiles.deleteTreeInside(root, inside))
        assertFalse(inside.exists()); assertEquals("precious", File(original, "world.dat").readText())   // the link was removed, the target was not
    }
    @Test fun deletingSomethingThatIsAlreadyGoneIsSuccess() = assertTrue(AtomicFiles.deleteTreeInside(tmp.newFolder("r"), File(tmp.root, "r/nope")))

    // ------------------------------------------------------------------ sizes and free space
    @Test fun treeBytesSumsFilesAndIsZeroForAMissingFolder() {
        val d = tmp.newFolder("d"); File(d, "a").writeBytes(ByteArray(10)); File(d, "s/b").apply { parentFile.mkdirs() }.writeBytes(ByteArray(25))
        assertEquals(35L, AtomicFiles.treeBytes(d)); assertEquals(0L, AtomicFiles.treeBytes(File(tmp.root, "missing")))
    }
    @Test fun realSpaceReportsFreeBytesEvenForAFolderThatDoesNotExistYet() {
        assertTrue(RealSpace.freeBytes(tmp.root) > 0); assertTrue(RealSpace.freeBytes(File(tmp.root, "not/yet/there")) > 0)
    }
}
