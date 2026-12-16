// Catalog compatibility guard.
//
// The launcher must never be built against a missing or invalid Liquid Games catalog. This script plugin adds
// `verifyGameCatalog` and makes every build task of the project (via `preBuild`) depend on it.
//
// Which catalog is checked:
//   1. `-PliquidGamesCatalog=<path>` (or ORG_GRADLE_PROJECT_liquidGamesCatalog), if given. It only changes WHICH file is
//      validated; it never skips validation, never falls back to the sibling, and is refused for any Release task.
//   2. otherwise the sibling production catalog: ../liquid-games/games/games.json (relative to the project root).
// There is deliberately no switch that turns the check off. `-x verifyGameCatalog` is rejected too (see the task-graph hook).
//
// The static rules mirror liquid-games/tools/check.py (they do not replace it: file existence and pack/large fingerprints are
// still check.py's job) plus the limits GameCatalog.kt applies when it silently drops an entry.

import groovy.json.JsonParserType
import groovy.json.JsonSlurper

val overrideProperty = "liquidGamesCatalog"
val catalogOverride: String? = providers.gradleProperty(overrideProperty).orNull
val siblingCatalog: File = rootProject.projectDir.resolve("../liquid-games/games/games.json")
val bundledCatalog: File = projectDir.resolve("src/main/assets/games/games.json")

fun isEmptyValue(v: Any?): Boolean =
    v == null || v == false || (v is CharSequence && v.isEmpty()) || (v is Number && v.toDouble() == 0.0) ||
        (v is Collection<*> && v.isEmpty()) || (v is Map<*, *> && v.isEmpty())

fun isWholeNumber(v: Any?): Boolean = v is Int || v is Long || v is java.math.BigInteger

/** Groovy's parser tolerates truncated input such as `{`; reject anything whose brackets and strings do not close. */
fun structurallyComplete(text: String): Boolean {
    val stack = ArrayList<Char>(); var inString = false; var escaped = false
    var last = ' '; var closedRoot = false
    for (c in text) {
        if (inString) { if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false; continue }
        if (c.isWhitespace()) continue
        if (closedRoot) return false                       // anything after the root value
        when (c) {
            '"' -> inString = true
            '{', '[' -> stack.add(c)
            '}', ']' -> {
                if (last == ',') return false              // trailing comma
                if (stack.isEmpty() || stack.removeAt(stack.size - 1) != (if (c == '}') '{' else '[')) return false
                if (stack.isEmpty()) closedRoot = true
            }
        }
        last = c
    }
    return stack.isEmpty() && !inString && closedRoot
}

/** Returns every problem found; an empty list means the catalog is acceptable. */
fun catalogProblems(text: String): List<String> {
    if (!structurallyComplete(text)) return listOf("not valid JSON: unbalanced brackets or an unterminated string")
    val parsed: Any? = try {
        JsonSlurper().setType(JsonParserType.CHARACTER_SOURCE).parseText(text)
    } catch (e: Exception) {
        return listOf("not valid JSON: ${e.message?.lineSequence()?.firstOrNull()}")
    }
    val data = parsed as? Map<*, *> ?: return listOf("the top level must be a JSON object")
    val errors = mutableListOf<String>()
    if (data["version"] != 2) errors += "version must be 2"
    val base = data["baseUrl"]
    if (base != null && base !is String) errors += "baseUrl must be a string"
    if (base is String && base.isNotEmpty()) {
        if (!base.startsWith("https://")) errors += "baseUrl must be empty or an https:// address"
        if (!base.endsWith("/")) errors += "baseUrl must end with /"
    }
    val relay = data["relay"]
    if (relay != null && relay !is String) errors += "relay must be a string"
    if (relay is String && relay.isNotEmpty() && !(relay.startsWith("wss://") && !relay.contains(' ') && relay.length < 200))
        errors += "relay must be empty or a wss:// address"

    val games = data["games"]
    if (games !is List<*>) return errors + "games must be a JSON array"
    if (games.isEmpty()) return errors + "the catalog lists no games"

    val hex = Regex("[0-9a-fA-F]{64}")
    val colour = Regex("#[0-9a-fA-F]{6}")
    val idRe = Regex("[a-z0-9-]+")
    val seen = HashSet<Any?>()
    games.forEachIndexed { index, item ->
        val g = item as? Map<*, *>
        if (g == null) { errors += "games[$index]: must be an object"; return@forEachIndexed }
        val gid = (g["id"] as? String)?.takeIf { it.isNotEmpty() } ?: "games[$index]"
        for (key in listOf("id", "title", "subtitle", "description", "icon", "color1", "color2", "entry", "category", "kind"))
            if (isEmptyValue(g[key])) errors += "$gid: missing '$key'"
        if (!seen.add(g["id"])) errors += "$gid: duplicate id"
        if (!(g["id"] is String && idRe.matches(g["id"] as String))) errors += "$gid: id must be lowercase letters, digits and dashes"
        for (key in listOf("color1", "color2"))
            if (!(g[key] is String && colour.matches(g[key] as String))) errors += "$gid: $key must look like #34c759"
        if (g["category"] !in listOf("Arcade", "Puzzle", "Together")) errors += "$gid: category must be Arcade, Puzzle or Together"
        val pl = g["players"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
        val pmin = pl["min"]; val pmax = pl["max"]
        if (!(isWholeNumber(pmin) && isWholeNumber(pmax) && (pmin as Number).toLong() >= 1 && pmin.toLong() <= (pmax as Number).toLong() && pmax.toLong() <= 4))
            errors += "$gid: players needs min/max between 1 and 4"
        val modes = g["modes"] as? List<*> ?: emptyList<Any?>()
        if (modes.isEmpty() || modes.any { it !in listOf("solo", "local", "online") })
            errors += "$gid: modes must be a list of solo, local, online"
        if (("online" in modes) != (g["net"] == true)) errors += "$gid: net must be true exactly when modes contains 'online'"
        val entry = g["entry"] as? String ?: ""
        if (entry.startsWith("/") || entry.contains("..") || entry.contains(":")) errors += "$gid: entry must be a plain relative path"
        else if (g["id"] is String && !entry.startsWith(g["id"].toString() + "/")) errors += "$gid: entry must live in the game's own folder ($gid/...)"
        val kind = g["kind"]
        if (kind !in listOf("builtin", "pack", "large")) errors += "$gid: kind must be builtin, pack or large"
        val size = g["size"]; val sha = g["sha256"]
        fun fingerprint(max: Long, what: String) {
            if (!(isWholeNumber(size) && (size as Number).toLong() in 1..max)) errors += "$gid: $what size must be between 1 byte and $max bytes"
            if (!(sha is String && hex.matches(sha))) errors += "$gid: $what sha256 must be 64 hex digits"
        }
        if (kind == "pack") {
            if (g["pack"] != "packs/$gid.zip") errors += "$gid: pack must be 'packs/$gid.zip'"
            fingerprint(5L * 1024 * 1024, "pack")
        }
        if (kind == "large") {
            if (g["large"] != "large/$gid.html") errors += "$gid: large must be 'large/$gid.html'"
            fingerprint(100L * 1024 * 1024, "large download")
        }
    }
    return errors
}

val verifyGameCatalog = tasks.register("verifyGameCatalog") {
    group = "verification"
    description = "Fails the build unless the Liquid Games catalog is present and compatible."
    // Always runs: there is no output a stale result could be reused from.
    outputs.upToDateWhen { false }
    val override = catalogOverride
    val sibling = siblingCatalog
    val bundled = bundledCatalog
    doLast {
        val source: File
        val label: String
        if (override != null) {
            if (override.isBlank()) throw GradleException("-P$overrideProperty is set but empty. Give a catalog path, or remove the property to use ${sibling.path}.")
            source = File(override)
            label = "override -P$overrideProperty"
            logger.warn("WARNING: catalog override active ($override). Production builds must use the sibling catalog ${sibling.path}.")
        } else {
            source = sibling
            label = "sibling catalog"
        }
        if (!source.isFile) {
            throw GradleException(
                "Liquid Games catalog not found at ${source.path} ($label).\n" +
                    "Check out liquid-games next to this repository (expected ${sibling.path}), or point -P$overrideProperty=<path to games.json> at one."
            )
        }
        val text = try { source.readText(Charsets.UTF_8) } catch (e: Exception) { throw GradleException("Could not read the Liquid Games catalog ${source.path}: ${e.message}") }
        val problems = catalogProblems(text)
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The Liquid Games catalog ${source.path} ($label) is not compatible with this launcher:\n" +
                    problems.take(25).joinToString("\n") { " - $it" } + (if (problems.size > 25) "\n - ... and ${problems.size - 25} more" else "")
            )
        }
        val count = (JsonSlurper().parseText(text) as Map<*, *>)["games"].let { (it as List<*>).size }
        logger.lifecycle("Game catalog OK: ${source.path} ($count games, $label)")
        if (bundled.isFile && bundled.readText(Charsets.UTF_8) != text)
            logger.warn("WARNING: the catalog bundled in the APK (${bundled.path}) differs from ${source.path}. Run liquid-games/tools/sync-to-launcher.sh to update it.")
    }
}

// Every build task of this project goes through preBuild.
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(verifyGameCatalog) }

gradle.taskGraph.whenReady {
    val thisProject = project.path
    val inProject = allTasks.filter { it.project.path == thisProject }
    val verifyPath = verifyGameCatalog.get().path
    if (inProject.any { it.name == "preBuild" } && !hasTask(verifyPath))
        throw GradleException("The game catalog check ($verifyPath) cannot be excluded from a build.")
    if (catalogOverride != null && inProject.any { it.name.contains("Release") })
        throw GradleException("-P$overrideProperty is for tests and debug builds only; release builds always use the sibling catalog ${siblingCatalog.path}.")
}
