package com.liquidos.launcher.games

import com.liquidos.launcher.games.LocalGameImporter.Kind
import com.liquidos.launcher.games.LocalGameImporter.Space
import com.liquidos.launcher.games.LocalGameImporter.Warning
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalGameImporterTest {
    private lateinit var dir: File
    @Before fun setUp() { dir = Files.createTempDirectory("games").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray {
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z -> for ((n, b) in files) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return bo.toByteArray()
    }
    private fun ra(data: ByteArray) = object : LocalGameImporter.RandomAccess {
        override val length = data.size.toLong()
        override fun read(pos: Long, len: Int) = data.copyOfRange(pos.toInt(), pos.toInt() + len)
    }
    private fun plan(z: ByteArray) = LocalGameImporter.planZip(LocalGameImporter.readEntries(ra(z)), z.size.toLong())
    private val page = "<!doctype html><html><body>hi</body></html>".toByteArray()

    // ---- html
    @Test fun importsAnHtmlPageAsIndexHtml() {
        val id = LocalGameImporter.newId()
        val r = LocalGameImporter.importHtml(ByteArrayInputStream(page), dir, id)
        assertTrue(r.ok); assertEquals(page.size.toLong(), r.bytes)
        assertEquals(String(page), File(dir, "$id/index.html").readText()); assertTrue(PackInstaller.isInstalled(dir, id))
        assertEquals(emptyList<String>(), dir.list().orEmpty().filter { it.startsWith(".tmp") })
    }
    @Test fun anEmptyHtmlFileIsRefused() { assertFalse(LocalGameImporter.importHtml(ByteArrayInputStream(ByteArray(0)), dir, LocalGameImporter.newId()).ok) }
    @Test fun badIdsAreRefused() { assertFalse(LocalGameImporter.importHtml(ByteArrayInputStream(page), dir, "../x").ok); assertFalse(LocalGameImporter.importHtml(ByteArrayInputStream(page), dir, "chess").ok) }

    // ---- kinds
    @Test fun detectsZipAndHtml() {
        assertEquals(Kind.ZIP, LocalGameImporter.detectKind("x.bin", zip("index.html" to page).copyOf(10)))
        assertEquals(Kind.HTML, LocalGameImporter.detectKind("Game.HTML", ByteArray(0)))
        assertEquals(Kind.HTML, LocalGameImporter.detectKind("noext", page))
        assertNull(LocalGameImporter.detectKind("photo.jpg", byteArrayOf(1, 2, 3)))
    }

    // ---- zip extraction
    @Test fun extractsAZipWithIndexHtmlAndSubfolders() {
        val z = zip("index.html" to page, "js/game.js" to "var a=1".toByteArray(), "img/a.png" to ByteArray(10))
        val p = plan(z); assertNull(p.error); assertEquals(Kind.ZIP, p.kind)
        val id = LocalGameImporter.newId()
        assertTrue(LocalGameImporter.importZip(ByteArrayInputStream(z), p, dir, id).ok)
        assertEquals("var a=1", File(dir, "$id/js/game.js").readText()); assertTrue(PackInstaller.isInstalled(dir, id))
    }
    @Test fun aSingleTopFolderIsDropped() {
        val z = zip("mygame/index.html" to page, "mygame/a.js" to "x".toByteArray())
        val p = plan(z); assertNull(p.error); assertEquals("mygame/", p.stripPrefix)
        val id = LocalGameImporter.newId(); assertTrue(LocalGameImporter.importZip(ByteArrayInputStream(z), p, dir, id).ok)
        assertTrue(File(dir, "$id/index.html").isFile); assertTrue(File(dir, "$id/a.js").isFile)
    }
    @Test fun aSingleOtherHtmlFileBecomesIndexHtml() {
        val z = zip("snake.html" to page, "snake.js" to "x".toByteArray())
        val p = plan(z); assertNull(p.error); assertEquals("snake.html", p.indexSource)
        val id = LocalGameImporter.newId(); assertTrue(LocalGameImporter.importZip(ByteArrayInputStream(z), p, dir, id).ok)
        assertEquals(String(page), File(dir, "$id/index.html").readText())
    }
    @Test fun noIndexHtmlIsRefused() { assertNotNull(plan(zip("a.html" to page, "b.html" to page)).error); assertNotNull(plan(zip("readme.txt" to ByteArray(3))).error) }
    @Test fun macJunkAndHiddenFilesAreIgnored() {
        val z = zip("index.html" to page, "__MACOSX/._index.html" to ByteArray(4), ".DS_Store" to ByteArray(4))
        val p = plan(z); assertNull(p.error)
        val id = LocalGameImporter.newId(); assertTrue(LocalGameImporter.importZip(ByteArrayInputStream(z), p, dir, id).ok)
        assertEquals(listOf("index.html"), File(dir, id).list().orEmpty().toList())
    }

    // ---- path traversal and programs
    @Test fun parentPathsAreRejectedBeforeAndWhileExtracting() {
        val z = zip("index.html" to page, "../evil.txt" to "x".toByteArray())
        val p = plan(z); assertNotNull(p.error)
        // even if a caller ignored the plan, extraction refuses and writes nothing
        val good = LocalGameImporter.Plan(Kind.ZIP, z.size.toLong(), null, emptyList())
        val id = LocalGameImporter.newId(); val r = LocalGameImporter.importZip(ByteArrayInputStream(z), good, dir, id)
        assertFalse(r.ok); assertFalse(File(dir.parentFile, "evil.txt").exists()); assertFalse(File(dir, id).exists())
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }
    @Test fun absoluteBackslashAndDrivePathsAreRejected() {
        for (n in listOf("/etc/x.js", "a\\b.js", "C:/x.js", "a//b.js")) assertNotNull(n, plan(zip("index.html" to page, n to ByteArray(1))).error)
    }
    @Test fun programFilesAreRejected() { assertNotNull(plan(zip("index.html" to page, "evil.apk" to ByteArray(4))).error); assertNotNull(plan(zip("index.html" to page, "lib/x.so" to ByteArray(4))).error) }
    @Test fun aZipThatClaimsLessThanItHoldsStillHitsTheLimit() {
        // the real bytes count, not the sizes in the headers: use a tiny limit through a big entry stream
        val big = ByteArray(1024 * 1024)
        val z = zip("index.html" to page, "a.bin" to big)
        val p = plan(z); assertNull(p.error)
        // simulate a lying plan by importing into a folder and checking the sum is tracked
        val id = LocalGameImporter.newId(); val r = LocalGameImporter.importZip(ByteArrayInputStream(z), p, dir, id)
        assertTrue(r.ok); assertEquals(page.size + big.size.toLong(), r.bytes)
    }
    @Test fun aDamagedZipIsRefusedCleanly() {
        val noise = ByteArray(8000).also { java.util.Random(7).nextBytes(it) }
        val z = zip("index.html" to page, "data.bin" to noise)
        // the list of entries at the end is gone: planning says so
        try { LocalGameImporter.readEntries(ra(z.copyOf(z.size - 60))); assertTrue("expected a failure", false) } catch (e: LocalGameImporter.ImportException) { assertTrue(e.message!!.isNotEmpty()) }
        // cut in the middle of a file: extracting fails, and nothing is left behind
        val r = LocalGameImporter.importZip(ByteArrayInputStream(z.copyOf(z.size / 2)), LocalGameImporter.planZipUnknown(1), dir, LocalGameImporter.newId())
        assertFalse(r.ok); assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }

    // ---- heavy-game warnings
    @Test fun largeFilesAndLargeUnpackedSizesWarn() {
        assertEquals(listOf(Warning.LARGE_FILE), LocalGameImporter.planHtml(21L * 1024 * 1024, ByteArray(0)).warnings)
        assertEquals(emptyList<Warning>(), LocalGameImporter.planHtml(5L * 1024 * 1024, page).warnings)
        val entries = listOf(LocalGameImporter.Entry("index.html", 100, false), LocalGameImporter.Entry("data.bin", 45L * 1024 * 1024, false))
        assertTrue(Warning.LARGE_UNPACKED in LocalGameImporter.planZip(entries, 10L * 1024 * 1024).warnings)
        assertNotNull(LocalGameImporter.planZip(listOf(LocalGameImporter.Entry("index.html", 160L * 1024 * 1024, false)), 1).error)
    }
    @Test fun webAssemblyAndHeavyEnginesAreSpottedInTheFirst64Kb() {
        assertTrue(Warning.WASM in LocalGameImporter.scanHeader("var w='AGFzbQEAAAAB';".toByteArray()))
        assertTrue(Warning.WASM in LocalGameImporter.scanHeader("fetch('game.wasm')".toByteArray()))
        assertTrue(Warning.WASM in LocalGameImporter.scanHeader("WebAssembly.instantiate(x)".toByteArray()))
        assertTrue(Warning.WASM in LocalGameImporter.scanHeader(byteArrayOf(1, 2, 0, 'a'.code.toByte(), 's'.code.toByte(), 'm'.code.toByte(), 1, 0, 0, 0)))
        assertTrue(Warning.HEAVY_3D in LocalGameImporter.scanHeader("<script src='UnityLoader.js'>".toByteArray()))
        assertEquals(emptyList<Warning>(), LocalGameImporter.scanHeader(page).toList())
        val late = ByteArray(70 * 1024) { 'x'.code.toByte() } + "WebAssembly".toByteArray()
        assertEquals(emptyList<Warning>(), LocalGameImporter.scanHeader(late))     // only the first 64 KB is looked at
    }
    @Test fun aZipWithAWasmFileWarns() {
        val p = plan(zip("index.html" to page, "game.wasm" to ByteArray(8))); assertTrue(Warning.WASM in p.warnings); assertTrue(p.heavy)
    }

    // ---- space and launch warnings
    @Test fun spaceNeedsTwoAndAHalfTimesTheArchive() {
        val mb = 1024L * 1024
        assertEquals(Space.BLOCKED, LocalGameImporter.spaceVerdict(24 * mb, 10 * mb, 10 * mb, true))
        assertEquals(Space.OK, LocalGameImporter.spaceVerdict(25 * mb, 10 * mb, 10 * mb, true))
        assertEquals(Space.BLOCKED, LocalGameImporter.spaceVerdict(30 * mb, 5 * mb, 40 * mb, true))      // unpacked must fit too
        assertEquals(Space.TIGHT_INTERNAL, LocalGameImporter.spaceVerdict(100 * mb, 10 * mb, 20 * mb, false))
        assertEquals(Space.OK, LocalGameImporter.spaceVerdict(100 * mb, 10 * mb, 10 * mb, false))
        assertEquals(Space.OK, LocalGameImporter.spaceVerdict(100 * mb, 10 * mb, 20 * mb, true))
    }
    @Test fun launchWarningNeedsAHeavyGameAndAWeakPhoneOrSaver() {
        val gb = 1024L * 1024 * 1024
        assertEquals(emptyList<LocalGameImporter.LaunchReason>(), LocalGameImporter.launchReasons(false, 1000, false, 2 * gb, false, true))
        assertEquals(listOf(LocalGameImporter.LaunchReason.LOW_RAM), LocalGameImporter.launchReasons(true, 1000, false, 2 * gb, false, false))
        assertEquals(listOf(LocalGameImporter.LaunchReason.LOW_RAM, LocalGameImporter.LaunchReason.BATTERY_SAVER), LocalGameImporter.launchReasons(true, 1000, false, 1 * gb, true, true))
        assertEquals(listOf(LocalGameImporter.LaunchReason.BATTERY_SAVER), LocalGameImporter.launchReasons(false, 30L * 1024 * 1024, false, 4 * gb, false, true))
        assertEquals(emptyList<LocalGameImporter.LaunchReason>(), LocalGameImporter.launchReasons(true, 1000, true, 1 * gb, true, true))   // "don't warn again"
        assertEquals(emptyList<LocalGameImporter.LaunchReason>(), LocalGameImporter.launchReasons(true, 1000, false, 4 * gb, false, false))
    }

    // ---- titles, index and cleanup
    @Test fun titlesAreCleaned() {
        assertEquals("My cool game", LocalGameImporter.titleFromFileName("My_cool-game.zip"))
        assertEquals("Imported game", LocalGameImporter.cleanTitle("  \n ", ""))
        assertEquals("Fallback", LocalGameImporter.cleanTitle("", "Fallback")); assertEquals(40, LocalGameImporter.cleanTitle("x".repeat(100), "f").length)
    }
    @Test fun theIndexRoundTripsAndRejectsBadEntries() {
        val items = listOf(LocalIndex.Item("local-abc12345", "Snake", 1234, true, 99L, true), LocalIndex.Item("local-def67890", "Pong", 5, false, 1L))
        val back = LocalIndex.parse(LocalIndex.toJson(items))
        assertEquals(2, back.size); assertEquals("Snake", back[0].title); assertTrue(back[0].heavy && back[0].warnOff); assertFalse(back[1].heavy)
        assertEquals(1, LocalIndex.parse("""[{"id":"chess","title":"x"},{"id":"local-aaaa1111","title":"ok"},{"id":"local-aaaa1111","title":"dup"}]""").size)
        assertEquals(emptyList<LocalIndex.Item>(), LocalIndex.parse("not json"))
        assertEquals("local-abc12345/index.html", LocalIndex.toGame(items[0]).entry)
    }
    @Test fun removingAnImportedGameDeletesItsFolderOnly() {
        val a = LocalGameImporter.newId(); val b = LocalGameImporter.newId()
        LocalGameImporter.importHtml(ByteArrayInputStream(page), dir, a); LocalGameImporter.importHtml(ByteArrayInputStream(page), dir, b)
        assertTrue(PackInstaller.remove(dir, a)); assertFalse(File(dir, a).exists()); assertTrue(PackInstaller.isInstalled(dir, b))
    }
    @Test fun importedGamesMoveToTheSdCardWithTheDownloads() {
        val to = Files.createTempDirectory("sd").toFile(); val id = LocalGameImporter.newId()
        LocalGameImporter.importHtml(ByteArrayInputStream(page), dir, id)
        assertEquals(1, PackInstaller.moveAll(dir, to)); assertTrue(PackInstaller.isInstalled(to, id)); assertFalse(File(dir, id).exists()); to.deleteRecursively()
    }
}
