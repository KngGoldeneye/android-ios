package com.liquidos.launcher.core

/**
 * Lets any piece of UI ask the user for a line of text without knowing which surface shows it. MainActivity installs
 * the real implementation (an iOS-style alert with a text field and the in-app keyboard).
 */
object Prompter {
    var impl: ((title: String, message: String?, initial: String, done: (String) -> Unit) -> Unit)? = null
    fun text(title: String, message: String? = null, initial: String = "", done: (String) -> Unit) {
        impl?.invoke(title, message, initial, done)
    }
}
