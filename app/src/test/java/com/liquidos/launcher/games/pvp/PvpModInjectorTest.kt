package com.liquidos.launcher.games.pvp

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PvpModInjectorTest {
    private val good = "(function(){try{var DB='_net_lax1dude_eaglercraft_v1_8_internal_PlatformFilesystem_1_8_8_worlds',ID='pvp_arena';" +
        "if(window.__pvpPreinstall)return;window.__pvpPreinstall='started';indexedDB.open(DB,1);}catch(e){}})();"

    // ------------------------------------------------------------------ which games
    @Test fun onlyTheLargeZeusGameIsInjected() {
        assertTrue(PvpModInjector.shouldInject("eaglercraft-zeus", true))
        assertFalse(PvpModInjector.shouldInject("eaglercraft-zeus", false))   // a pack that reuses the id is not the large build
        assertFalse(PvpModInjector.shouldInject("snake", false))
        assertFalse(PvpModInjector.shouldInject("some-other-large-game", true))
        assertFalse(PvpModInjector.shouldInject("", true))
        assertFalse(PvpModInjector.shouldInject("Eaglercraft-Zeus", true))    // exact id only
    }

    // ------------------------------------------------------------------ validation
    @Test fun aWellFormedScriptIsAccepted() = assertTrue(PvpModInjector.validate(good))
    @Test fun emptyOrShapelessScriptsAreRejected() {
        assertFalse(PvpModInjector.validate(""))
        assertFalse(PvpModInjector.validate("alert(1)"))
        assertFalse(PvpModInjector.validate(good.removeSuffix("})();")))
    }
    @Test fun scriptsMissingTheMarkersAreRejected() {
        assertFalse(PvpModInjector.validate(good.replace("pvp_arena", "other_mod")))
        assertFalse(PvpModInjector.validate(good.replace("_net_lax1dude_eaglercraft_v1_8_internal_PlatformFilesystem_1_8_8_worlds", "x")))
        assertFalse(PvpModInjector.validate(good.replace("window.__pvpPreinstall", "window.x")))
    }
    @Test fun networkAndEvaluationPrimitivesAreRejected() {
        for (bad in listOf("fetch(", "XMLHttpRequest", "new WebSocket", "https://evil.example/x.js", "http://x", "eval(", "Function(", "importScripts", "document.write", "innerHTML", "sendBeacon")) {
            assertFalse("should reject $bad", PvpModInjector.validate(good.replace("indexedDB.open(DB,1);", "$bad;indexedDB.open(DB,1);")))
        }
    }
    @Test fun oversizedScriptsAreRejected() =
        assertFalse(PvpModInjector.validate(good.replace("}catch", "var x='" + "a".repeat(PvpModInjector.MAX_SCRIPT_BYTES) + "';}catch")))

    // ------------------------------------------------------------------ loading
    @Test fun loadReturnsAValidScript() = assertEquals(good, PvpModInjector.load { ByteArrayInputStream(good.toByteArray()) })
    @Test fun loadRejectsInvalidOversizedAndUnreadableAssets() {
        assertNull(PvpModInjector.load { ByteArrayInputStream("not a script".toByteArray()) })
        assertNull(PvpModInjector.load { ByteArrayInputStream(ByteArray(PvpModInjector.MAX_SCRIPT_BYTES + 10) { 'a'.code.toByte() }) })
        assertNull(PvpModInjector.load { throw IOException("missing asset") })
        assertNull(PvpModInjector.load { object : InputStream() { override fun read(): Int = throw IOException("boom") } })
    }

    // ------------------------------------------------------------------ the real bundled asset
    private fun asset(): File = listOf("src/main/assets/pvp/preinstall.js", "app/src/main/assets/pvp/preinstall.js").map { File(it) }.first { it.exists() }

    @Test fun theBundledAssetIsValidAndSmall() {
        val f = asset()
        val text = PvpModInjector.load { f.inputStream() }
        assertNotNull("the bundled preinstall.js must pass validate()", text)
        assertTrue("asset is ${f.length()} bytes", f.length() < PvpModInjector.MAX_SCRIPT_BYTES)
    }
    @Test fun theBundledAssetKeepsTheUsersModsAndChoice() {
        val t = asset().readText()
        assertTrue(t.contains("list.mods.some"))                // adds our id only if absent, never replaces the list
        assertTrue(t.contains("indexedDB.open(DB,1)"))          // opens Zeus's database at its own version
    }
}
