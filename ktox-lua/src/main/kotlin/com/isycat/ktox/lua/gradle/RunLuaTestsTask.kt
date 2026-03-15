package com.isycat.ktox.lua.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.DebugLib
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File

/**
 * Gradle task that discovers and runs Lua test files using the bundled LuaJ
 * interpreter (pure-JVM Lua 5.2 — no system `lua` required).
 *
 * Test files are discovered from [luaTestDirectory] (default: `src/test/lua`).
 * Each `.lua` file in that directory is executed in a shared LuaJ environment
 * that already has `ktox-test-lib.lua` loaded, providing `ktox_test()`,
 * `ktox_assert_eq()`, `ktox_assert_true()`, etc.
 *
 * The task fails if any `ktox_test()` assertion fails or if a test file throws
 * an uncaught error.
 *
 * JUnit-compatible XML reports are written to [resultsDirectory]
 * (default: `build/test-results/runLuaTests`) so that IntelliJ IDEA, CI
 * systems, and other JUnit-aware tools can discover the results.
 *
 * Configure the test directory via the `kotlinToLua` extension:
 * ```kotlin
 * kotlinToLua {
 *     luaTestDirectory = layout.projectDirectory.dir("test/lua")
 * }
 * ```
 * Then run: `./gradlew runLuaTests`
 */
@DisableCachingByDefault
abstract class RunLuaTestsTask : DefaultTask() {
    /**
     * Root directory containing the generated `.lua` files produced by
     * [TranspileKotlinToLuaTask].  Used as the Lua package root so that
     * `require("math/Calculator")` resolves correctly.
     */
    @get:Internal
    abstract val luaDirectory: DirectoryProperty

    /**
     * Directory containing Lua test files (files ending in `.lua`).
     * Defaults to `src/test/lua` relative to the project directory.
     * If the directory does not exist the task is skipped silently.
     */
    @get:Internal
    abstract val luaTestDirectory: DirectoryProperty

    /**
     * Directory where JUnit-compatible XML test reports are written.
     * Defaults to `<buildDir>/test-results/runLuaTests`.
     * Tools such as IntelliJ IDEA and most CI systems (Jenkins, GitHub Actions,
     * etc.) discover these reports automatically.
     */
    @get:OutputDirectory
    abstract val resultsDirectory: DirectoryProperty

    init {
        // Always re-run: test execution has observable side-effects.
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun runTests() {
        val testDir = luaTestDirectory.asFile.orNull
        if (testDir == null || !testDir.exists()) {
            logger.lifecycle(
                "Lua test directory not found — skipping Lua tests. " +
                    "Set `kotlinToLua { luaTestDirectory.set(...) }` to configure.",
            )
            return
        }

        val testFiles =
            testDir
                .walkTopDown()
                .filter { it.isFile && it.name.endsWith(".lua") }
                .toList()
                .sortedBy { it.name }

        if (testFiles.isEmpty()) {
            logger.lifecycle("No Lua test files found in ${testDir.absolutePath} — skipping.")
            return
        }

        val luaDir = luaDirectory.get().asFile
        val resultsDir = resultsDirectory.get().asFile.also { it.mkdirs() }

        val globals = JsePlatform.standardGlobals()

        // Replace the default file-based package searcher (same fix as RunLuaTask to avoid
        // file-descriptor leaks on Windows with LuaJ's built-in loader).
        val searchers = globals["package"]["searchers"]
        searchers.rawset(
            2,
            object : OneArgFunction() {
                override fun call(modName: LuaValue): LuaValue {
                    val moduleRelPath = modName.tojstring().replace('/', File.separatorChar)
                    val file =
                        luaDir
                            .resolve("$moduleRelPath.lua")
                            .takeIf { it.exists() }
                            ?: luaDir
                                .resolve("$moduleRelPath${File.separatorChar}init.lua")
                                .takeIf { it.exists() }
                            ?: return valueOf(
                                "\n\tno file '${luaDir.absolutePath}/$moduleRelPath.lua'",
                            )
                    return globals.load(file.readText(), "@${file.name}")
                }
            },
        )

        val existingPath = globals["package"]["path"].tojstring()
        globals["package"]["path"] = LuaValue.valueOf("$existingPath;${luaDir.absolutePath}/?.lua")

        // Alias println → print so transpiled Kotlin code works out of the box.
        globals["println"] = globals["print"]
        globals.load(DebugLib())

        // Load the ktox-test-lib.lua runtime helpers globally before running any test file.
        val testLibStream =
            this::class.java.classLoader.getResourceAsStream("ktox-test-lib.lua")
                ?: throw GradleException("ktox-test-lib.lua not found in plugin classpath")
        val testLibSource = testLibStream.reader().use { it.readText() }
        try {
            globals.load(testLibSource, "@ktox-test-lib.lua").call()
        } catch (e: LuaError) {
            throw GradleException("Failed to load ktox-test-lib.lua: ${e.message}", e)
        }

        // Run every test file in the shared environment, tracking per-file results for XML output.
        var fileErrors = 0
        for (testFile in testFiles) {
            logger.lifecycle("  Running ${testFile.name}")
            globals.load(DebugLib())

            // Snapshot the results count so we can attribute new results to this file.
            val prevCount = globals.get("_ktox_test_results").length()

            var fileError: String? = null
            try {
                val source = testFile.readText()
                globals.load(source, "@${testFile.name}").call()
            } catch (e: LuaError) {
                logger.error("Lua error in ${testFile.name}: ${e.message}")
                fileError = e.message ?: "unknown error"
                fileErrors++
            }

            // Collect the test cases added by this file and write a JUnit XML report.
            val resultsTable = globals.get("_ktox_test_results")
            val newCount = resultsTable.length()
            val testCases = (prevCount + 1..newCount).map { i ->
                val entry = resultsTable.rawget(i)
                LuaTestCase(
                    name = entry.rawget("name").tojstring(),
                    passed = entry.rawget("passed").toboolean(),
                    error = entry.rawget("error").takeIf { !it.isnil() }?.tojstring(),
                    time = entry.rawget("time").todouble(),
                )
            }

            val suiteName = testFile.nameWithoutExtension
            val xmlFile = resultsDir.resolve("TEST-$suiteName.xml")
            writeJUnitXml(xmlFile, suiteName, testCases, listOfNotNull(fileError))
        }

        // Read accumulated pass/fail counts set by ktox-test-lib.lua.
        val pass = globals.get("_ktox_tests_pass").toint()
        val fail = globals.get("_ktox_tests_fail").toint()

        logger.lifecycle(
            "Lua tests: $pass passed, $fail failed" +
                (if (fileErrors > 0) ", $fileErrors file error(s)" else ""),
        )
        logger.lifecycle("JUnit XML reports written to: ${resultsDir.absolutePath}")

        if (fail > 0 || fileErrors > 0) {
            throw GradleException(
                "Lua tests failed: $fail assertion failure(s)" +
                    (if (fileErrors > 0) ", $fileErrors file error(s)" else ""),
            )
        }
    }

    /** Holds the result of a single `ktox_test()` invocation. */
    private data class LuaTestCase(
        val name: String,
        val passed: Boolean,
        val error: String?,
        val time: Double,
    )

    /** Writes a JUnit-compatible XML report for a single Lua test file. */
    private fun writeJUnitXml(
        outputFile: File,
        suiteName: String,
        testCases: List<LuaTestCase>,
        fileErrors: List<String>,
    ) {
        val failures = testCases.count { !it.passed }
        val errors = fileErrors.size
        val tests = testCases.size + errors
        val totalTime = testCases.sumOf { it.time }

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<testsuite name="${suiteName.xmlEscape()}" tests="$tests" """ +
                """failures="$failures" errors="$errors" time="${"%.3f".format(totalTime)}">""",
        )

        for (tc in testCases) {
            sb.appendLine(
                """    <testcase name="${tc.name.xmlEscape()}" """ +
                    """classname="${suiteName.xmlEscape()}" time="${"%.3f".format(tc.time)}">""",
            )
            if (!tc.passed) {
                val msg = tc.error?.xmlEscape() ?: "assertion failed"
                sb.appendLine("""        <failure message="$msg">$msg</failure>""")
            }
            sb.appendLine("    </testcase>")
        }

        for (err in fileErrors) {
            val msg = err.xmlEscape()
            sb.appendLine(
                """    <testcase name="file error" classname="${suiteName.xmlEscape()}" time="0.000">""",
            )
            sb.appendLine("""        <error message="$msg">$msg</error>""")
            sb.appendLine("    </testcase>")
        }

        sb.append("</testsuite>")
        outputFile.writeText(sb.toString())
    }

    private fun String.xmlEscape(): String =
        replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
