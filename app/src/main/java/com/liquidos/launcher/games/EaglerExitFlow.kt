package com.liquidos.launcher.games

/**
 * The interim "leave Eaglercraft" flow, kept free of views so it can be unit tested on the JVM.
 *
 * The Zeus client exposes no supported way to learn that a world has finished saving or that its integrated server has stopped, so the launcher
 * cannot know. Instead of guessing, leaving is a two-step, player-confirmed route: first the player is told how to use the game's own
 * "Save and Quit to Title", then they must confirm that leaving may still lose progress. Nothing here observes the game, uses a timer, or
 * treats the title screen as proof of anything; the only way out is [confirmExit], which succeeds once.
 *
 *     NONE --begin--> GUIDE --returnedToTitle--> CONFIRM --confirmExit--> NONE (and the caller closes the game)
 *                       |  returnToGame / dismiss        |  keepPlaying / dismiss
 *                       +-------------> NONE <-----------+
 */
class EaglerExitFlow {
    enum class Stage { NONE, GUIDE, CONFIRM }

    var stage = Stage.NONE
        private set

    /** A leave dialog is on screen. */
    val isOpen: Boolean get() = stage != Stage.NONE

    /** Back or the "‹ Games" control was used. True only if the first dialog should now be shown; a second request while one is open is ignored. */
    fun begin(): Boolean {
        if (stage != Stage.NONE) return false
        stage = Stage.GUIDE
        return true
    }

    /** "Return to Game" on the first dialog. */
    fun returnToGame(): Boolean {
        if (stage != Stage.GUIDE) return false
        stage = Stage.NONE
        return true
    }

    /** "I've Returned to Title" on the first dialog: the second confirmation should now be shown. */
    fun returnedToTitle(): Boolean {
        if (stage != Stage.GUIDE) return false
        stage = Stage.CONFIRM
        return true
    }

    /** "Keep Playing" on the second dialog. */
    fun keepPlaying(): Boolean {
        if (stage != Stage.CONFIRM) return false
        stage = Stage.NONE
        return true
    }

    /**
     * "Exit Game" on the second dialog. True at most once per confirmation, so a double tap (or a tap racing a Back press) can never close
     * the game twice; false from any other stage, so the game can never be closed without both dialogs having been answered.
     */
    fun confirmExit(): Boolean {
        if (stage != Stage.CONFIRM) return false
        stage = Stage.NONE
        return true
    }

    /** The dialog went away some other way (Back closed it, or the game is gone). Never closes anything. */
    fun dismiss() {
        stage = Stage.NONE
    }

    /** The words shown to the player. They are constants so a test can hold them to the rule that the launcher never claims a world is saved. */
    object Text {
        const val GUIDE_TITLE = "Before leaving your world"
        const val GUIDE_INTRO = "To give your world the best chance of saving:"
        val GUIDE_STEPS = listOf(
            "Return to the game.",
            "Open the Minecraft Game Menu (the ESC button on screen).",
            "Choose Save and Quit to Title.",
            "Wait until the Minecraft title screen appears.",
            "Come back here and confirm that you want to leave.",
        )
        const val GUIDE_LIMIT = "The launcher cannot verify that saving has completed, so it cannot promise that your world is saved. " +
            "Not in a world yet? Then there is nothing to save."
        const val GUIDE_RETURN = "Return to Game"
        const val GUIDE_AT_TITLE = "I've Returned to Title"

        const val CONFIRM_TITLE = "Exit Eaglercraft?"
        const val CONFIRM_MESSAGE = "The launcher cannot verify that saving has completed. Leaving now may result in lost progress."
        const val CONFIRM_KEEP = "Keep Playing"
        const val CONFIRM_EXIT = "Exit Game"
    }
}
