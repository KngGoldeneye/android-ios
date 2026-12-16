package com.liquidos.launcher.games

import com.liquidos.launcher.games.RendererGuard.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RendererGuardTest {
    /** Records every call; [kill] simulates the renderer process dying, after which only destroy() is acceptable. */
    private class Recording : WebHandle {
        val calls = mutableListOf<String>()
        var dead = false
        val callsAfterDeath = mutableListOf<String>()
        var failGraceful = false
        private fun rec(n: String) { calls += n; if (dead && n != "destroy") callsAfterDeath += n }
        fun kill() { dead = true }
        fun count(n: String) = calls.count { it == n }
        override fun load(url: String) = rec("load")
        override fun evaluate(js: String) = rec("evaluate")
        override fun onPause() = rec("onPause")
        override fun onResume() = rec("onResume")
        override fun pauseTimers() = rec("pauseTimers")
        override fun resumeTimers() = rec("resumeTimers")
        override fun stopLoading() { rec("stopLoading"); if (failGraceful) error("boom") }
        override fun loadBlank() { rec("loadBlank"); if (failGraceful) error("boom") }
        override fun removeAllViews() { rec("removeAllViews"); if (failGraceful) error("boom") }
        override fun destroy() = rec("destroy")
    }

    private fun guard(h: Recording = Recording()) = RendererGuard(h) to h

    @Test fun normalFadeCompletionKeepsTheGracefulShutdownInOrder() {
        val (g, h) = guard()
        assertTrue(g.load("https://x/"))
        assertTrue(g.beginClose())
        assertEquals(Phase.CLOSING, g.phase)
        assertEquals(listOf("load"), h.calls)            // nothing is torn down while the fade runs
        g.finishClose()
        assertEquals(listOf("load", "stopLoading", "loadBlank", "removeAllViews", "destroy"), h.calls)
        assertEquals(Phase.DESTROYED, g.phase)
    }

    @Test fun rendererDeathDuringFadeNeverTouchesTheDeadWebViewExceptDestroy() {
        val (g, h) = guard()
        g.beginClose()
        h.kill(); g.onRendererGone()
        g.evaluate("x"); g.load("u"); g.pause(); g.resume()      // late callbacks from the page
        g.finishClose()
        assertEquals(listOf("destroy"), h.calls)
        assertTrue(h.callsAfterDeath.isEmpty())
    }

    @Test fun rendererDeathWhileActiveIsReportedOnceAndBlocksEveryOperation() {
        val (g, h) = guard()
        h.kill()
        assertTrue(g.onRendererGone())                    // caller closes the game
        assertFalse(g.onRendererGone())                   // repeated callback: no second close
        assertFalse(g.isUsable)
        assertFalse(g.load("u")); assertFalse(g.evaluate("js")); assertFalse(g.pause()); assertFalse(g.resume())
        assertTrue(h.calls.isEmpty())
        g.beginClose(); g.finishClose()
        assertEquals(listOf("destroy"), h.calls)
    }

    @Test fun rendererDeathDuringFadeIsNotReportedAsAnActiveDeath() {
        val (g, _) = guard()
        g.beginClose()
        assertFalse(g.onRendererGone())                   // the game is already closing: nothing more to close
        assertTrue(g.rendererGone)
    }

    @Test fun activityDestructionDuringFadeDestroysImmediatelyAndOnlyOnce() {
        val (g, h) = guard()
        g.beginClose()
        g.hostDestroyed()
        assertEquals(Phase.DESTROYED, g.phase)
        assertEquals(1, h.count("destroy"))
        g.finishClose()                                   // the fade's end action fires afterwards (cancelled animator)
        g.hostDestroyed()
        assertEquals(1, h.count("destroy"))
    }

    @Test fun activityDestructionWithADeadRendererOnlyDestroys() {
        val (g, h) = guard()
        h.kill(); g.onRendererGone(); g.beginClose()
        g.hostDestroyed()
        assertEquals(listOf("destroy"), h.calls)
    }

    @Test fun repeatedCloseRequestsBeginTheCloseOnce() {
        val (g, h) = guard()
        assertTrue(g.beginClose())
        assertFalse(g.beginClose()); assertFalse(g.beginClose())
        g.finishClose(); g.finishClose()
        assertFalse(g.beginClose())                       // and not after destruction either
        assertEquals(1, h.count("destroy")); assertEquals(1, h.count("stopLoading")); assertEquals(1, h.count("loadBlank"))
    }

    @Test fun repeatedRendererCallbacksAreHarmless() {
        val (g, h) = guard()
        h.kill()
        repeat(5) { g.onRendererGone() }
        g.finishClose(); repeat(3) { g.onRendererGone() }
        assertEquals(listOf("destroy"), h.calls)
    }

    @Test fun noOperationsAreAllowedOnceClosingHasBegunOrAfterDestruction() {
        val (g, h) = guard()
        g.beginClose()
        assertFalse(g.load("u")); assertFalse(g.evaluate("j")); assertFalse(g.pause()); assertFalse(g.resume())
        g.finishClose()
        assertFalse(g.load("u")); assertFalse(g.evaluate("j"))
        assertEquals(listOf("stopLoading", "loadBlank", "removeAllViews", "destroy"), h.calls)
    }

    @Test fun healthyActiveWebViewReceivesPageOperations() {
        val (g, h) = guard()
        assertTrue(g.load("u")); assertTrue(g.evaluate("j")); assertTrue(g.pause()); assertTrue(g.resume())
        assertEquals(listOf("load", "evaluate", "onPause", "pauseTimers", "onResume", "resumeTimers"), h.calls)
    }

    @Test fun aFailingGracefulStepStillDestroysExactlyOnce() {
        val (g, h) = guard(Recording().apply { failGraceful = true })
        g.beginClose(); g.finishClose(); g.finishClose()
        assertEquals(1, h.count("destroy"))
    }

    @Test fun exactlyOnceDestructionAcrossEveryOrderOfTheThreeTriggers() {
        val triggers: List<(RendererGuard) -> Unit> = listOf({ it.finishClose() }, { it.hostDestroyed() }, { it.onRendererGone() })
        fun perms(l: List<Int>): List<List<Int>> = if (l.size <= 1) listOf(l) else l.flatMap { x -> perms(l - x).map { listOf(x) + it } }
        for (order in perms(listOf(0, 1, 2))) for (closeFirst in listOf(true, false)) {
            val (g, h) = guard()
            if (closeFirst) g.beginClose()
            order.forEach { triggers[it](g) }
            g.finishClose()                               // whatever happened, the owner finishes it
            assertEquals("order=$order closeFirst=$closeFirst", 1, h.count("destroy"))
            assertEquals(Phase.DESTROYED, g.phase)
        }
    }
}
