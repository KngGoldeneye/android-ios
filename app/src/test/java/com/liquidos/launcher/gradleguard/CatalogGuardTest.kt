package com.liquidos.launcher.gradleguard

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Runs the REAL gradle/catalog-guard.gradle.kts in scratch Gradle projects (no network, no Android plugin).
 * Scratch layout mirrors production: `<scratch>/android-ios` (root + `app`) next to `<scratch>/liquid-games/games/games.json`.
 */
class CatalogGuardTest {
    private lateinit var scratch: File
    private lateinit var root: File
    private lateinit var sibling: File
    private val bundled get() = File(root, "app/src/main/assets/games/games.json")

    @Before fun setUp() {
        scratch = Files.createTempDirectory("catalog-guard").toFile()
        root = File(scratch, "android-ios")
        sibling = File(scratch, "liquid-games/games/games.json")
        File(root, "gradle").mkdirs()
        File(root, "app").mkdirs()
        File(root, "settings.gradle.kts").writeText("rootProject.name = \"scratch\"\ninclude(\":app\")\n")
        File(realRoot, "gradle/catalog-guard.gradle.kts").copyTo(File(root, "gradle/catalog-guard.gradle.kts"))
        writeAppBuild(wired = true)
        writeCatalog(bundled, validCatalog())          // what the APK would ship; matches the default sibling
    }

    @After fun tearDown() { scratch.deleteRecursively() }

    private fun writeAppBuild(wired: Boolean, applyFirst: Boolean = false) {
        val tasks = """
            tasks.register("preBuild")
            tasks.register("clean")
            tasks.register("assembleDebug") { dependsOn("preBuild") }
            tasks.register("assembleRelease") { dependsOn("preBuild") }
        """.trimIndent() + "\n"
        val apply = "apply(from = rootProject.file(\"gradle/catalog-guard.gradle.kts\"))\n"
        File(root, "app/build.gradle.kts").writeText(
            when {
                !wired -> tasks
                applyFirst -> apply + tasks
                else -> tasks + apply
            }
        )
    }

    private fun writeCatalog(file: File, text: String) { file.parentFile.mkdirs(); file.writeText(text) }
    private fun writeSibling(text: String = validCatalog()) = writeCatalog(sibling, text)

    private fun run(vararg args: String, env: Map<String, String> = emptyMap(), fail: Boolean = false): BuildResult {
        val runner = GradleRunner.create()
            .withProjectDir(root)
            .withTestKitDir(testKitDir)
            .withEnvironment(System.getenv() + env)
            .withArguments(listOf("--stacktrace") + args)
        if (gradleHome.isNotEmpty()) runner.withGradleInstallation(File(gradleHome))
        return if (fail) runner.buildAndFail() else runner.build()
    }

    private fun guardOutcome(r: BuildResult) = r.task(":app:verifyGameCatalog")?.outcome

    // ---------------------------------------------------------------- the sibling catalog

    @Test fun validSiblingCatalogPasses() {
        writeSibling()
        val r = run(":app:assembleDebug")
        assertEquals(TaskOutcome.SUCCESS, guardOutcome(r))
        assertTrue(r.output, "Game catalog OK" in r.output && "sibling catalog" in r.output && "3 games" in r.output)
    }

    @Test fun missingSiblingCatalogFailsClearly() {
        val r = run(":app:assembleDebug", fail = true)
        assertEquals(TaskOutcome.FAILED, guardOutcome(r))
        assertTrue(r.output, "Liquid Games catalog not found at" in r.output)
        assertTrue(r.output, "liquid-games/games/games.json" in r.output && "-PliquidGamesCatalog" in r.output)
        assertNull(r.task(":app:assembleDebug"))      // nothing built after the guard failed
    }

    @Test fun siblingGuardRunsBeforeAnyOtherBuildTask() {
        writeSibling()
        val r = run(":app:assembleDebug")
        val order = r.tasks.map { it.path }
        assertTrue(order.toString(), order.indexOf(":app:verifyGameCatalog") < order.indexOf(":app:preBuild"))
        assertTrue(order.toString(), order.indexOf(":app:preBuild") < order.indexOf(":app:assembleDebug"))
    }

    @Test fun applyingTheScriptBeforePreBuildExistsStillWires() {
        writeAppBuild(wired = true, applyFirst = true)
        val r = run(":app:assembleDebug", fail = true)   // no sibling: must still be stopped
        assertEquals(TaskOutcome.FAILED, guardOutcome(r))
    }

    // ---------------------------------------------------------------- the explicit override

    @Test fun explicitOverrideIsUsedWhenThereIsNoSibling() {
        val other = File(scratch, "elsewhere/catalog.json").also { writeCatalog(it, validCatalog()) }
        val r = run(":app:assembleDebug", "-PliquidGamesCatalog=${other.path}")
        assertEquals(TaskOutcome.SUCCESS, guardOutcome(r))
        assertTrue(r.output, "override -PliquidGamesCatalog" in r.output && "WARNING: catalog override active" in r.output)
    }

    @Test fun overrideWinsOverTheSiblingAndIsStillValidated() {
        writeSibling()                                                  // valid sibling
        val bad = File(scratch, "elsewhere/bad.json").also { writeCatalog(it, "{}") }
        val r = run(":app:assembleDebug", "-PliquidGamesCatalog=${bad.path}", fail = true)
        assertTrue(r.output, "bad.json" in r.output && "not compatible" in r.output)
    }

    @Test fun missingOverrideNeverFallsBackToTheSibling() {
        writeSibling()
        val r = run(":app:assembleDebug", "-PliquidGamesCatalog=${scratch.path}/nope.json", fail = true)
        assertTrue(r.output, "nope.json" in r.output && "not found" in r.output)
    }

    @Test fun emptyOverrideIsRejectedNotIgnored() {
        writeSibling()
        val r = run(":app:assembleDebug", "-PliquidGamesCatalog=", fail = true)
        assertTrue(r.output, "is set but empty" in r.output)
    }

    @Test fun overrideCanBeGivenThroughTheEnvironmentToo() {
        val other = File(scratch, "elsewhere/catalog.json").also { writeCatalog(it, validCatalog()) }
        val r = run(":app:assembleDebug", env = mapOf("ORG_GRADLE_PROJECT_liquidGamesCatalog" to other.path))
        assertTrue(r.output, "override -PliquidGamesCatalog" in r.output)
    }

    @Test fun releaseBuildsRefuseAnOverride() {
        val other = File(scratch, "elsewhere/catalog.json").also { writeCatalog(it, validCatalog()) }
        val r = run(":app:assembleRelease", "-PliquidGamesCatalog=${other.path}", fail = true)
        assertTrue(r.output, "release builds always use the sibling catalog" in r.output)
        writeSibling()                                                  // and the sibling releases fine
        assertEquals(TaskOutcome.SUCCESS, guardOutcome(run(":app:assembleRelease")))
    }

    // ---------------------------------------------------------------- sibling precedence

    @Test fun siblingTakesPrecedenceOverAnyOtherCatalogLyingAround() {
        writeSibling("{}")                                              // invalid sibling ...
        writeCatalog(File(root, "app/src/main/assets/games/games.json"), validCatalog())   // ... valid bundled copy
        writeCatalog(File(scratch, "liquid-games/games.json"), validCatalog())             // ... and a valid decoy
        val r = run(":app:assembleDebug", fail = true)
        assertTrue(r.output, "liquid-games/games/games.json" in r.output && "not compatible" in r.output)
    }

    @Test fun bundledCopyThatDiffersOnlyWarns() {
        writeSibling()
        writeCatalog(bundled, validCatalog(extraGame = true))
        val r = run(":app:assembleDebug")
        assertTrue(r.output, "bundled in the APK" in r.output && "differs" in r.output)
    }

    @Test fun bundledCopyThatDiffersFailsReleaseBuilds() {
        writeSibling()
        writeCatalog(bundled, validCatalog(extraGame = true))
        val r = run(":app:assembleRelease", fail = true)
        assertTrue(r.output, "Release builds must ship the production catalog" in r.output)
    }

    @Test fun invalidOrMissingBundledCatalogFailsEveryBuild() {
        writeSibling()
        writeCatalog(bundled, "{\"version\":2,\"games\":[{}]}")
        assertTrue(run(":app:assembleDebug", fail = true).output.contains("bundled in the APK"))
        bundled.delete()
        assertTrue(run(":app:assembleDebug", fail = true).output.contains("the APK bundles is missing"))
    }

    @Test fun cleanAndReportingTasksNeedNoCatalog() {
        // nothing built, nothing to guard: no sibling exists here
        run(":app:clean"); run("tasks"); run("help")
    }

    // ---------------------------------------------------------------- invalid JSON / structure

    @Test fun invalidJsonFailsClearly() {
        for (bad in listOf("", "   ", "{", "{\"version\":2,\"games\":[", "not json", "{\"version\":2,} ", "{\"version\":2,\"games\":[]} trailing")) {
            writeSibling(bad)
            val r = run(":app:assembleDebug", fail = true)
            assertTrue("input <$bad>:\n${r.output}", "not valid JSON" in r.output || "must be a JSON object" in r.output || "lists no games" in r.output)
        }
    }

    @Test fun topLevelMustBeAnObject() {
        writeSibling("[]")
        assertTrue(run(":app:assembleDebug", fail = true).output.contains("top level must be a JSON object"))
    }

    @Test fun incompatibleStructureIsReportedInFull() {
        writeSibling(
            """
            {"version": 1, "baseUrl": "http://x", "relay": "ws://nope", "games": [
              {"id": "Bad_Id", "title": "t", "subtitle": "s", "description": "d", "icon": "i", "color1": "red", "color2": "#12345",
               "entry": "../x", "category": "Racing", "kind": "weird", "players": {"min": 3, "max": 2}, "modes": ["solo", "bogus"], "net": true},
              {"id": "dup", "title": "t", "subtitle": "s", "description": "d", "icon": "i", "color1": "#000000", "color2": "#ffffff",
               "entry": "dup/index.html", "category": "Arcade", "kind": "pack", "pack": "packs/other.zip", "size": 0, "sha256": "abc",
               "players": {"min": 1, "max": 1}, "modes": ["solo"], "net": false},
              {"id": "dup", "title": "t", "subtitle": "s", "description": "d", "icon": "i", "color1": "#000000", "color2": "#ffffff",
               "entry": "dup/index.html", "category": "Arcade", "kind": "large", "large": "large/x.html", "size": 104857601,
               "sha256": "${"g".repeat(64)}", "players": {"min": 1, "max": 1}, "modes": ["solo"], "net": false}
            ]}
            """.trimIndent()
        )
        val out = run(":app:assembleDebug", fail = true).output
        for (expected in listOf(
            "version must be 2", "baseUrl must be empty or an https:// address", "baseUrl must end with /", "relay must be empty or a wss:// address",
            "id must be lowercase", "color1 must look like", "color2 must look like", "category must be Arcade, Puzzle or Together", "kind must be builtin, pack or large",
            "players needs min/max between 1 and 4", "modes must be a list", "net must be true exactly when", "entry must be a plain relative path",
            "dup: duplicate id", "pack must be 'packs/dup.zip'", "pack size must be between", "pack sha256 must be 64 hex digits",
            "large must be 'large/dup.html'", "large download size must be between", "large download sha256 must be 64 hex digits"
        )) assertTrue("missing <$expected> in\n$out", expected in out)
    }

    @Test fun everyRequiredFieldIsEnforced() {
        val keys = listOf("id", "title", "subtitle", "description", "icon", "color1", "color2", "entry", "category", "kind")
        val games = keys.joinToString(",") { k ->
            val fields = linkedMapOf(
                "id" to "\"g-$k\"", "title" to "\"t\"", "subtitle" to "\"s\"", "description" to "\"d\"", "icon" to "\"i\"",
                "color1" to "\"#000000\"", "color2" to "\"#ffffff\"", "entry" to "\"g-$k/index.html\"", "category" to "\"Arcade\"", "kind" to "\"builtin\""
            )
            fields.remove(k)
            fields["players"] = "{\"min\":1,\"max\":1}"; fields["modes"] = "[\"solo\"]"; fields["net"] = "false"
            "{" + fields.entries.joinToString(",") { "\"${it.key}\":${it.value}" } + "}"
        }
        writeSibling("{\"version\":2,\"games\":[$games]}")
        val out = run(":app:assembleDebug", fail = true).output
        for (k in keys) assertTrue("no complaint about '$k' in\n$out", "missing '$k'" in out)
    }

    @Test fun gamesMustBeAnonEmptyArray() {
        writeSibling("{\"version\":2}")
        assertTrue(run(":app:assembleDebug", fail = true).output.contains("games must be a JSON array"))
        writeSibling("{\"version\":2,\"games\":{}}")
        assertTrue(run(":app:assembleDebug", fail = true).output.contains("games must be a JSON array"))
        writeSibling("{\"version\":2,\"games\":[]}")
        assertTrue(run(":app:assembleDebug", fail = true).output.contains("lists no games"))
    }

    // ---------------------------------------------------------------- wiring and bypass attempts

    @Test fun theRealAppBuildScriptAppliesTheGuard() {
        val text = File(realRoot, "app/build.gradle.kts").readText()
        assertTrue("app/build.gradle.kts must apply gradle/catalog-guard.gradle.kts", appliesGuard(text))
    }

    @Test fun removingTheWiringIsDetectedAndWouldDisableTheGuard() {
        val real = File(realRoot, "app/build.gradle.kts").readText()
        val withoutApply = real.lines().filterNot { "catalog-guard" in it }.joinToString("\n")
        val commentedOut = real.lines().joinToString("\n") { if ("catalog-guard" in it) "// $it" else it }
        assertTrue(appliesGuard(real))
        assertFalse(appliesGuard(withoutApply))
        assertFalse(appliesGuard(commentedOut))
        // why the static check matters: a build script without the apply line happily builds with no catalog at all
        writeAppBuild(wired = false)
        val r = run(":app:assembleDebug")
        assertNull(r.task(":app:verifyGameCatalog"))
        assertTrue("Game catalog OK" !in r.output)
    }

    @Test fun excludingTheGuardTaskIsRefused() {
        writeSibling()
        val r = run(":app:assembleDebug", "-x", "verifyGameCatalog", fail = true)
        assertTrue(r.output, "cannot be excluded" in r.output)
        assertNull(r.task(":app:assembleDebug"))
    }

    @Test fun excludingPreBuildOrAnyUpstreamTaskIsRefusedToo() {
        // the guard is hung off preBuild, so removing preBuild from the graph must not remove the guard
        for (excluded in listOf("preBuild", ":app:preBuild")) {
            val r = run(":app:assembleDebug", "-x", excluded, fail = true)
            assertTrue("-x $excluded:\n${r.output}", "cannot be excluded" in r.output)
            assertNull(r.task(":app:assembleDebug"))
        }
        writeSibling()                                                  // and with a good catalog the same flags are still refused
        assertTrue(run(":app:assembleDebug", "-x", "preBuild", fail = true).output.contains("cannot be excluded"))
    }

    @Test fun noPropertyEnvironmentOrSystemPropertyTurnsTheGuardOff() {
        // no catalog anywhere: every one of these must still fail
        val attempts = listOf(
            listOf("-PskipCatalogCheck=true"), listOf("-PskipGameCatalog"), listOf("-PliquidGamesSkip=true"), listOf("-Pliquid.skipCatalog=1"),
            listOf("-PliquidGamesCatalog.skip=true"), listOf("-DskipCatalogCheck=true"), listOf("-Dliquid.skip=true"), listOf("--offline"),
            listOf("-Pandroid.skipCatalog=true"), listOf("-PliquidGamesCatalog=skip")
        )
        for (a in attempts) {
            val r = run(":app:assembleDebug", *a.toTypedArray(), fail = true)
            assertEquals("attempt $a", TaskOutcome.FAILED, guardOutcome(r))
        }
        val env = mapOf("SKIP_CATALOG_CHECK" to "1", "LIQUID_SKIP_CATALOG" to "true", "ORG_GRADLE_PROJECT_skipCatalogCheck" to "true", "CI" to "true")
        assertEquals(TaskOutcome.FAILED, guardOutcome(run(":app:assembleDebug", env = env, fail = true)))
    }

    @Test fun theGuardTaskHasNoSkipSwitchInItsSource() {
        val src = File(realRoot, "gradle/catalog-guard.gradle.kts").readText()
        // the only user-controlled input is WHICH catalog is read; nothing may make the check conditional
        assertEquals(1, Regex("providers\\.(gradleProperty|systemProperty|environmentVariable)\\(").findAll(src).count())
        assertTrue(src.contains("providers.gradleProperty(overrideProperty)"))
        assertFalse(Regex("(?i)skip|disable|bypass|enabled\\s*=").containsMatchIn(src.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
            .replace("There is deliberately no switch", "")))
    }

    // ---------------------------------------------------------------- scratch copy: the guard really runs every time

    @Test fun guardRunsOnEveryBuildAndNeverReusesAnEarlierResult() {
        writeSibling()
        assertEquals(TaskOutcome.SUCCESS, guardOutcome(run(":app:assembleDebug")))
        assertEquals(TaskOutcome.SUCCESS, guardOutcome(run(":app:assembleDebug")))   // not UP-TO-DATE
        writeSibling("{\"version\":2,\"games\":[{}]}")                                // tamper between builds
        assertEquals(TaskOutcome.FAILED, guardOutcome(run(":app:assembleDebug", fail = true)))
        File(sibling.path).delete()                                                   // remove it entirely
        assertEquals(TaskOutcome.FAILED, guardOutcome(run(":app:assembleDebug", fail = true)))
        writeSibling()                                                                // and restore
        assertNotNull(run(":app:assembleDebug").task(":app:verifyGameCatalog"))
    }

    @Test fun theProductionCatalogFileIsNotTouchedByTheTests() {
        // the tests only ever write inside their scratch directory
        assertTrue(scratch.canonicalPath.startsWith(File(System.getProperty("java.io.tmpdir")).canonicalPath))
    }

    // ----------------------------------------------------------------

    private fun assertNull(x: Any?) = org.junit.Assert.assertNull(x)

    /** True when the build script applies the guard on a line that is not commented out. */
    private fun appliesGuard(buildScript: String) =
        buildScript.lines().any { l -> !l.trim().startsWith("//") && Regex("apply\\(\\s*from\\s*=.*gradle/catalog-guard\\.gradle\\.kts").containsMatchIn(l) }

    private fun game(id: String, kind: String, extra: String = "") =
        """{"id":"$id","title":"T","subtitle":"S","description":"D","icon":"I","color1":"#112233","color2":"#445566","entry":"$id/index.html",
            "category":"Arcade","players":{"min":1,"max":1},"modes":["solo"],"net":false,"kind":"$kind"$extra}"""

    private fun validCatalog(extraGame: Boolean = false): String {
        val sha = "a".repeat(64)
        val games = mutableListOf(
            game("snake", "builtin"),
            game("sudoku", "pack", ""","pack":"packs/sudoku.zip","size":1234,"sha256":"$sha""""),
            game("zeus", "large", ""","large":"large/zeus.html","size":76315884,"sha256":"$sha"""")
        )
        if (extraGame) games += game("extra", "builtin")
        return """{"version":2,"baseUrl":"https://example.test/games/","relay":"wss://relay.example.test","games":[${games.joinToString(",")}]}"""
    }

    companion object {
        private val realRoot = File(System.getProperty("liquid.repoRoot") ?: error("liquid.repoRoot is not set"))
        private val gradleHome = System.getProperty("liquid.gradleHome").orEmpty()
        private lateinit var testKitDir: File

        @BeforeClass @JvmStatic fun beforeAll() { testKitDir = Files.createTempDirectory("testkit").toFile() }
        @AfterClass @JvmStatic fun afterAll() { testKitDir.deleteRecursively() }
    }
}
