package com.liquidos.launcher.core

/** A tiny built-in word predictor for the launcher keyboard: prefix completion over common English words plus a few next-word guesses. */
object Predictor {
    private val words = ("the be to of and a in that have i it for not on with he as you do at this but his by from they we say her she or an will my one all would there their what so up out if about who get which go me when make can like time no just him know take people into year your good some could them see other than then now look only come its over think also back after use two how our work first well way even new want because any these give day most us is are was were been has had did does am im ill ive dont cant wont thanks thank please hello hey hi yes okay ok sorry great love home today tomorrow tonight morning night right now soon later maybe really very much more here where why where need send call text message meet tomorrow lunch dinner coffee free busy ready going coming running looking working watching waiting thinking feeling happy tired sure awesome amazing beautiful friend family mother father brother sister phone number address email password picture video music song game movie book school office store place weekend monday tuesday wednesday thursday friday saturday sunday january february march april june july august september october november december").split(" ").distinct()

    private val next = mapOf(
        "i" to listOf("am", "have", "will"), "the" to listOf("best", "same", "first"), "you" to listOf("are", "can", "have"),
        "thank" to listOf("you", "god", "goodness"), "see" to listOf("you", "what", "if"), "how" to listOf("are", "is", "do"),
        "what" to listOf("are", "is", "do"), "good" to listOf("morning", "night", "luck"), "is" to listOf("it", "there", "the"),
        "it" to listOf("is", "was", "will"), "do" to listOf("you", "not", "it"), "see" to listOf("you", "what", "if"), "on" to listOf("the", "my", "a"),
        "going" to listOf("to", "on", "home"), "let" to listOf("me", "us", "you"), "can" to listOf("you", "we", "I")
    )

    /** Up to three completions of [prefix] (lowercased compare), most common first, never the prefix itself. */
    fun complete(prefix: String): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val p = prefix.lowercase()
        return words.filter { it.startsWith(p) && it != p }.take(3)
    }

    /** Guesses for the word after [previous]. */
    fun after(previous: String?): List<String> =
        next[previous?.lowercase()] ?: listOf("I", "The", "I'm")

    /** Re-applies the capitalisation style of [typed] to [suggestion]. */
    fun matchCase(typed: String, suggestion: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> suggestion.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> suggestion.replaceFirstChar { it.uppercase() }
        else -> suggestion
    }
}
