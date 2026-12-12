package com.liquidos.launcher.games

/**
 * The Games app's search. Every word you type has to match somewhere in a game's title, subtitle, description, category or
 * "players · offline/online" line, so "2 player", "chess", "offline" or "puzzle" all work. Title matches come first.
 * Plain Kotlin, so it is unit-tested.
 */
object GameSearch {
    fun filter(games: List<Game>, query: String): List<Game> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return games
        val scored = ArrayList<Pair<Game, Int>>()
        for (g in games) {
            val title = g.title.lowercase()
            val sub = g.subtitle.lowercase()
            val rest = (g.description + " " + g.category + " " + g.meta).lowercase()
            var score = 0
            var all = true
            for (w in words) {
                score += when {
                    title.startsWith(w) -> 6
                    title.split(' ', '-').any { it.startsWith(w) } -> 5
                    title.contains(w) -> 4
                    sub.contains(w) -> 2
                    rest.contains(w) -> 1
                    else -> { all = false; 0 }
                }
                if (!all) break
            }
            if (all) scored.add(g to score)
        }
        return scored.sortedByDescending { it.second }.map { it.first }   // sortedBy is stable: games with equal scores keep the catalog order
    }
}
