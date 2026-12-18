package com.liquidos.launcher.games.pvp

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PvpStorageReportTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun put(root: File, rel: String, n: Int) = File(root, rel).apply { parentFile.mkdirs() }.writeBytes(ByteArray(n))

    @Test fun anEmptyOrMissingRootReportsZeroInEveryCategory() {
        val r = PvpStorageReport(File(tmp.root, "none")); assertEquals(5, r.lines().size); assertTrue(r.lines().all { it.bytes == 0L }); assertEquals(0L, r.total())
    }
    @Test fun eachCategoryIsMeasuredSeparatelyAndTheTotalAddsUp() {
        val root = tmp.newFolder("pvp")
        put(root, "worlds/w1/level.dat", 1000); put(root, "worlds/w1/region/r.mca", 2000); put(root, "bots/a.json", 30); put(root, "models/m.json", 400)
        put(root, "history/h.json", 5); put(root, "tmp/op/x", 70); put(root, "journal/op.json", 8)
        val by = PvpStorageReport(root).lines().associate { it.label to it.bytes }
        assertEquals(3000L, by["Converted world copies"]); assertEquals(30L, by["Bot profiles"]); assertEquals(400L, by["Exported models"])
        assertEquals(5L, by["Match history"]); assertEquals(78L, by["Temporary files"])                       // tmp + journal
        assertEquals(3513L, PvpStorageReport(root).total())
    }
    @Test fun measuringNeverDeletesOrChangesAnything() {
        val root = tmp.newFolder("pvp"); put(root, "worlds/w/f", 10); val before = root.walkTopDown().count()
        PvpStorageReport(root).total(); PvpStorageReport(root).lines(); assertEquals(before, root.walkTopDown().count()); assertEquals(10L, File(root, "worlds/w/f").length())
    }
    @Test fun theReportAgreesWithTheStoresOwnAccounting() {
        val root = File(tmp.root, "pvp"); val src = tmp.newFolder("src"); File(src, "a").writeBytes(ByteArray(5000)); File(src, "b/c").apply { parentFile.mkdirs() }.writeBytes(ByteArray(77))
        val store = PvpWorldStore(root, SpaceProbe { 1L shl 40 }); store.convert(src, "s1", "n")
        assertEquals(store.usageBytes(), PvpStorageReport(root).lines().first { it.label == "Converted world copies" }.bytes)
    }
}
