package com.liquidos.launcher.games.pvp

import java.io.File

/** What PvP data takes on disk, by category, for the storage screen. Measuring only: nothing here deletes anything. */
class PvpStorageReport(private val root: File) {
    data class Line(val label: String, val bytes: Long)
    fun lines(): List<Line> = listOf(
        Line("Converted world copies", AtomicFiles.treeBytes(File(root, "worlds"))),
        Line("Bot profiles", AtomicFiles.treeBytes(File(root, "bots"))),
        Line("Exported models", AtomicFiles.treeBytes(File(root, "models"))),
        Line("Match history", AtomicFiles.treeBytes(File(root, "history"))),
        Line("Temporary files", AtomicFiles.treeBytes(File(root, "tmp")) + AtomicFiles.treeBytes(File(root, "journal"))))
    fun total(): Long = lines().sumOf { it.bytes }
}
