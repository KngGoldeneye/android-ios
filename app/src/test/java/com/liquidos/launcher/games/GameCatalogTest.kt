package com.liquidos.launcher.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCatalogTest {
    private val sha = "a".repeat(64)

    private fun builtin(id: String) = """{"id":"$id","title":"T $id","subtitle":"s","description":"d","icon":"x","color1":"#112233","color2":"#445566","entry":"$id/index.html","category":"Arcade","players":{"min":1,"max":1},"modes":["solo"],"net":false,"kind":"builtin"}"""
    private fun pack(id: String, size: Long = 5000, hash: String = sha, extra: String = "") =
        """{"id":"$id","title":"P $id","subtitle":"s","description":"d","icon":"x","color1":"#112233","color2":"#445566","entry":"$id/index.html","category":"Puzzle","players":{"min":2,"max":4},"modes":["local","online"],"net":true,"kind":"pack","pack":"packs/$id.zip","size":$size,"sha256":"$hash"$extra}"""
    private fun doc(base: String, vararg games: String, version: Int = 2) = """{"version":$version,"baseUrl":"$base","games":[${games.joinToString(",")}]}"""
    private fun large(id: String, size: Long = 76_315_884, hash: String = sha, path: String = "large/$id.html") =
        """{"id":"$id","title":"Large $id","subtitle":"s","description":"d","icon":"x","color1":"#112233","color2":"#445566","entry":"$id/index.html","category":"Arcade","players":{"min":1,"max":1},"modes":["solo"],"net":false,"kind":"large","large":"$path","size":$size,"sha256":"$hash"}"""

    @Test fun parsesAGoodCatalog() {
        val c = GameCatalog.parse(doc("https://x.github.io/g/", builtin("snake"), pack("dots")))!!
        assertEquals("https://x.github.io/g/", c.baseUrl); assertEquals(2, c.games.size)
        val d = c.games[1]; assertFalse(d.builtin); assertEquals("2–4 players", d.playersText); assertEquals("On this phone · Online", d.modesText); assertEquals(0xFF112233.toInt(), d.color1)
    }

    @Test fun rejectsTheWrongVersionAndGarbage() {
        assertNull(GameCatalog.parse(doc("", builtin("a"), version = 1))); assertNull(GameCatalog.parse("not json")); assertNull(GameCatalog.parse("{}"))
    }

    @Test fun dropsBadEntriesButKeepsGoodOnes() {
        val bad = listOf(
            pack("a/b"), pack("UP"), pack("x", size = 0), pack("y", size = 99L * 1024 * 1024), pack("z", hash = "xyz"),
            pack("w").replace("packs/w.zip", "packs/other.zip"), pack("v").replace("v/index.html", "../index.html"), pack("u").replace("u/index.html", "/u/index.html"),
            pack("t").replace("t/index.html", "https:t/index.html"), pack("s").replace("\"kind\":\"pack\"", "\"kind\":\"script\""))
        val c = GameCatalog.parse(doc("", pack("ok"), *bad.toTypedArray()))!!
        assertEquals(listOf("ok"), c.games.map { it.id })
    }

    @Test fun ignoresADuplicateIdAndClampsPlayers() {
        val c = GameCatalog.parse(doc("", pack("a"), pack("a", size = 7000), pack("b").replace("\"max\":4", "\"max\":99")))!!
        assertEquals(2, c.games.size); assertEquals(5000L, c.games[0].size); assertEquals(4, c.games[1].maxPlayers)
    }

    @Test fun baseUrlMustBeHttpsAndEndWithASlash() {
        for (b in listOf("http://x/", "https://x", "ftp://x/", "https://x y/", "")) assertEquals("'$b'", "", GameCatalog.parse(doc(b, builtin("a")))!!.baseUrl)
        assertEquals("https://x/", GameCatalog.parse(doc("https://x/", builtin("a")))!!.baseUrl)
    }

    @Test fun readsAValidRelayAndIgnoresABadOne() {
        fun withRelay(r: String) = GameCatalog.parse(doc("", builtin("a")).replace("\"baseUrl\"", "\"relay\":\"$r\",\"baseUrl\""))!!.relay
        assertEquals("wss://r.example.com", withRelay("wss://r.example.com")); assertEquals("ws://192.168.1.5:8080", withRelay("ws://192.168.1.5:8080"))
        for (bad in listOf("https://r.example.com", "wss://a b", "javascript:alert(1)", "")) assertEquals("'$bad'", "", withRelay(bad))
    }

    @Test fun anUnknownColourFallsBackInsteadOfCrashing() {
        val c = GameCatalog.parse(doc("", pack("a").replace("#112233", "red")))!!
        assertEquals(0xFF5E5CE6.toInt(), c.games[0].color1)
    }

    @Test fun aRemoteCatalogCanOnlyAddOrUpdateDownloads() {
        val bundled = GameCatalog.parse(doc("https://real/", builtin("snake"), pack("dots", size = 5000)))!!
        val remote = GameCatalog.parse(doc("https://evil/", builtin("snake").replace("T snake", "HACKED"), builtin("virus"), pack("dots", size = 6000), pack("newgame")))!!
        val merged = GameCatalog.merge(bundled, remote)
        assertEquals(listOf("snake", "dots", "newgame"), merged.map { it.id })
        assertEquals("T snake", merged[0].title)                                   // built-in entries come from the APK
        assertEquals(6000L, merged[1].size)                                        // downloads can be updated
        assertTrue(merged.none { it.id == "virus" })                               // no builtin game without files in the APK
        assertEquals("https://real/", bundled.baseUrl)                             // callers keep the bundled baseUrl, never the remote one
    }

    @Test fun aRemoteDownloadCannotTakeOverABuiltInId() {
        val bundled = GameCatalog.parse(doc("", builtin("snake")))!!
        val remote = GameCatalog.parse(doc("", pack("snake")))!!
        val merged = GameCatalog.merge(bundled, remote)
        assertEquals(1, merged.size); assertTrue(merged[0].builtin)
    }


    @Test fun parsesAValidLargeDownload() {
        val c = GameCatalog.parse(doc("https://real.example/games/", large("eaglercraft-zeus")))!!
        val g = c.games.single()
        assertFalse(g.builtin)
        assertTrue(g.isLarge)
        assertEquals("", g.pack)
        assertEquals("large/eaglercraft-zeus.html", g.largeFile)
        assertEquals(76_315_884L, g.size)
        assertEquals(sha, g.sha256)
    }

    @Test fun rejectsInvalidLargeDownloadPathsSizesAndHashes() {
        val bad = listOf(
            large("badpath", path = "https://evil.example/game.html"),
            large("wrongpath", path = "large/other.html"),
            large("traversal", path = "large/../game.html"),
            large("empty", size = 0),
            large("too-big", size = 101L * 1024L * 1024L),
            large("bad-hash", hash = "not-a-hash")
        )
        val c = GameCatalog.parse(doc("https://real.example/", *bad.toTypedArray()))!!
        assertTrue(c.games.isEmpty())
    }

    @Test fun remoteCatalogCanAddLargeDownloads() {
        val bundled = GameCatalog.parse(doc("https://real.example/", builtin("snake")))!!
        val remote = GameCatalog.parse(doc("https://evil.example/", large("eaglercraft-zeus")))!!
        val merged = GameCatalog.merge(bundled, remote)
        assertEquals(listOf("snake", "eaglercraft-zeus"), merged.map { it.id })
        assertTrue(merged[1].isLarge)
        assertEquals("https://real.example/", bundled.baseUrl)
    }

    @Test fun withoutAValidRemoteTheBundledListStays() {
        val bundled = GameCatalog.parse(doc("", builtin("snake"), pack("dots")))!!
        assertEquals(listOf("snake", "dots"), GameCatalog.merge(bundled, null).map { it.id })
        assertNotNull(GameCatalog.merge(bundled, null))
    }
}
