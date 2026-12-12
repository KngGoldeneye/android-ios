package com.liquidos.launcher.games

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackInstallerTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("packs").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray {
        val b = ByteArrayOutputStream()
        ZipOutputStream(b).use { z -> for ((n, d) in files) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
        return b.toByteArray()
    }
    private fun good() = zip("index.html" to "<html>hi</html>".toByteArray(), "img/a.png" to ByteArray(10) { 1 })
    private fun install(z: ByteArray, id: String = "game", size: Long = z.size.toLong(), sha: String = PackInstaller.sha256(z)) =
        PackInstaller.install(z, size, sha, dir, id)
    private fun leftovers() = dir.list()!!.filter { it.startsWith(".tmp") }

    @Test fun installsAGoodPack() {
        val r = install(good())
        assertTrue(r.error, r.ok)
        assertTrue(PackInstaller.isInstalled(dir, "game"))
        assertEquals("<html>hi</html>", File(dir, "game/index.html").readText())
        assertTrue(File(dir, "game/img/a.png").isFile)
        assertTrue(leftovers().isEmpty())
    }

    @Test fun rejectsAWrongFingerprint() {
        val r = install(good(), sha = "0".repeat(64))
        assertFalse(r.ok); assertFalse(PackInstaller.isInstalled(dir, "game")); assertTrue(leftovers().isEmpty())
    }

    @Test fun rejectsAWrongSize() { assertFalse(install(good(), size = 5).ok) }

    @Test fun rejectsPathTraversal() {
        for (name in listOf("../evil.html", "a/../../evil.html", "/abs.html", "a\\b.html", "C:evil.html")) {
            val r = install(zip("index.html" to ByteArray(1), name to ByteArray(1)))
            assertFalse("$name should be rejected", r.ok)
        }
        assertFalse(File(dir.parentFile, "evil.html").exists())
        assertTrue(leftovers().isEmpty())
    }

    @Test fun rejectsFileTypesThatCouldRunCode() {
        for (name in listOf("lib.so", "x.dex", "app.apk", "run.sh", "x.exe", "noext")) {
            assertFalse("$name should be rejected", install(zip("index.html" to ByteArray(1), name to ByteArray(1))).ok)
        }
    }

    @Test fun rejectsHiddenFiles() { assertFalse(install(zip("index.html" to ByteArray(1), ".secret.json" to ByteArray(1))).ok) }

    @Test fun needsAnIndexHtml() { assertFalse(install(zip("game.html" to ByteArray(1))).ok) }

    @Test fun rejectsTooManyFiles() {
        val files = (0..PackInstaller.MAX_FILES).map { "f$it.txt" to ByteArray(1) }.toTypedArray()
        assertFalse(install(zip("index.html" to ByteArray(1), *files)).ok)
    }

    @Test fun rejectsAZipBomb() {
        val big = ByteArray((PackInstaller.MAX_UNPACKED_BYTES + 1024).toInt())      // compresses to almost nothing
        val z = zip("index.html" to ByteArray(1), "big.json" to big)
        assertTrue("pack is small enough to pass the download limit", z.size < PackInstaller.MAX_PACK_BYTES)
        assertFalse(install(z).ok); assertTrue(leftovers().isEmpty())
    }

    @Test fun aFailedUpdateKeepsTheOldInstall() {
        assertTrue(install(good()).ok)
        val bad = zip("index.html" to ByteArray(1), "../x.html" to ByteArray(1))
        assertFalse(install(bad).ok)
        assertEquals("<html>hi</html>", File(dir, "game/index.html").readText())
    }

    @Test fun reinstallReplacesTheOldFiles() {
        assertTrue(install(good()).ok)
        assertTrue(install(zip("index.html" to "<html>v2</html>".toByteArray())).ok)
        assertEquals("<html>v2</html>", File(dir, "game/index.html").readText())
        assertFalse(File(dir, "game/img/a.png").exists())
    }

    @Test fun removeFreesTheSpace() {
        assertTrue(install(good()).ok)
        assertTrue(PackInstaller.sizeOnDisk(File(dir, "game")) > 0)
        assertTrue(PackInstaller.remove(dir, "game"))
        assertFalse(PackInstaller.isInstalled(dir, "game")); assertFalse(File(dir, "game").exists())
        assertTrue(PackInstaller.remove(dir, "game"))              // removing twice is fine
    }

    @Test fun rejectsBadIds() {
        for (id in listOf("", "..", "a/b", "A", "x".repeat(41), "a b")) assertFalse("'$id'", install(good(), id = id).ok)
        assertFalse(PackInstaller.remove(dir, "../x"))
    }

    @Test fun formatsSizes() {
        assertEquals("900 bytes", PackInstaller.format(900)); assertEquals("4.8 KB", PackInstaller.format(4915)); assertEquals("1.5 MB", PackInstaller.format(1572864))
    }

    // ---- moving downloads between phone storage and the SD card
    private fun game(root: java.io.File, id: String, text: String) { val d = java.io.File(root, id); java.io.File(d, "sub").mkdirs(); java.io.File(d, "index.html").writeText(text); java.io.File(d, "sub/a.js").writeText(text + text) }

    @Test fun moveAllMovesInstalledGamesAndLeavesNothingBehind() {
        val from = kotlin.io.path.createTempDirectory("from").toFile(); val to = kotlin.io.path.createTempDirectory("to").toFile()
        game(from, "chess", "c"); game(from, "pool", "pp"); java.io.File(from, "junk").mkdirs(); java.io.File(from, ".tmp-x").mkdirs()
        assertEquals(2, PackInstaller.moveAll(from, to))
        assertTrue(PackInstaller.isInstalled(to, "chess") && PackInstaller.isInstalled(to, "pool"))
        assertEquals("cc", java.io.File(to, "chess/sub/a.js").readText())
        assertFalse(PackInstaller.isInstalled(from, "chess")); assertFalse(java.io.File(from, "pool").exists())
        assertTrue(java.io.File(from, "junk").exists())      // not a game: left alone
        assertEquals(emptyList<String>(), to.list().orEmpty().filter { it.startsWith(".tmp") })
    }

    @Test fun moveAllReplacesAnOlderCopyAtTheDestination() {
        val from = kotlin.io.path.createTempDirectory("from").toFile(); val to = kotlin.io.path.createTempDirectory("to").toFile()
        game(to, "chess", "old"); game(from, "chess", "new")
        assertEquals(1, PackInstaller.moveAll(from, to)); assertEquals("new", java.io.File(to, "chess/index.html").readText())
    }

    @Test fun moveAllToTheSameFolderOrAMissingOneDoesNothing() {
        val a = kotlin.io.path.createTempDirectory("a").toFile(); game(a, "chess", "c")
        assertEquals(0, PackInstaller.moveAll(a, a)); assertEquals(0, PackInstaller.moveAll(java.io.File(a, "nope"), a)); assertTrue(PackInstaller.isInstalled(a, "chess"))
    }
}
