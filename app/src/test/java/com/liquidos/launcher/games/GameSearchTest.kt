package com.liquidos.launcher.games

import org.junit.Assert.assertEquals
import org.junit.Test

class GameSearchTest {
    private fun g(id: String, title: String, sub: String, cat: String, min: Int, max: Int, modes: List<String>) =
        Game(id, title, sub, "$title. $sub", "x", 0, 0, "$id/index.html", cat, min, max, modes, modes.contains("online"), false, "packs/$id.zip", 1000, "", false)

    private val all = listOf(
        g("chess", "Chess", "The classic, with every rule.", "Together", 2, 2, listOf("local")),
        g("checkers", "Checkers", "Jump, capture, make a king.", "Together", 2, 2, listOf("local")),
        g("pool", "8-Ball Pool", "Pot your balls, then the 8.", "Together", 2, 2, listOf("local")),
        g("sudoku", "Sudoku", "Fill the grid.", "Puzzle", 1, 1, listOf("solo")),
        g("connect4", "Connect Four", "Four in a row.", "Together", 2, 2, listOf("local", "online")),
        g("wordle", "Word Guess", "Six tries to find the word.", "Puzzle", 1, 1, listOf("solo")))

    private fun ids(q: String) = GameSearch.filter(all, q).map { it.id }

    @Test fun emptyQueryKeepsEverythingInOrder() { assertEquals(all.map { it.id }, ids("")); assertEquals(all.map { it.id }, ids("   ")) }
    @Test fun matchesTitlePrefixAnyCase() { assertEquals(listOf("chess", "checkers"), ids("ch")) }
    @Test fun everyWordMustMatch() { assertEquals(listOf("connect4"), ids("four online")); assertEquals(emptyList<String>(), ids("chess online")) }
    @Test fun titleMatchesComeBeforeOtherMatches() { assertEquals("pool", ids("ball").first()); assertEquals(listOf("pool"), ids("8 ball")) }
    @Test fun findsByCategoryAndPlayers() { assertEquals(listOf("sudoku", "wordle"), ids("puzzle")); assertEquals(listOf("sudoku", "wordle"), ids("solo")); assertEquals(listOf("connect4"), ids("online")) }
    @Test fun findsBySubtitleWords() { assertEquals(listOf("checkers"), ids("jump")); assertEquals(listOf("wordle"), ids("tries")) }
    @Test fun noMatchGivesEmptyList() { assertEquals(emptyList<String>(), ids("zzz")) }
}
