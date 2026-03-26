package com.isycat.ktox.lua.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.TestEventReporter
import org.gradle.api.tasks.testing.TestEventReporterFactory
import org.gradle.work.DisableCachingByDefault
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.lib.DebugLib
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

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
 * Live Gradle test events are emitted via [TestEventReporterFactory] (Gradle
 * 8.3+), which also generates an HTML report in [htmlReportsDirectory].
 * IntelliJ IDEA and the Gradle Tooling API receive per-test
 * started/succeeded/failed notifications in real time.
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

    /**
     * Directory where Gradle stores its internal binary test result format.
     * Used by [TestEventReporterFactory] as the basis for HTML report
     * generation.  Defaults to `<buildDir>/test-results/runLuaTests/binary`.
     */
    @get:OutputDirectory
    abstract val binaryResultsDirectory: DirectoryProperty

    /**
     * Directory where the HTML test report is written.
     * Defaults to `<buildDir>/reports/tests/runLuaTests`.
     * Open `index.html` in this directory after the build to browse results.
     */
    @get:OutputDirectory
    abstract val htmlReportsDirectory: DirectoryProperty

    /**
     * Gradle build service that creates live test event reporters.
     * Injected automatically by Gradle (requires Gradle 8.3+).
     * Enables IntelliJ IDEA and Tooling API clients to show test results in
     * real time and triggers HTML report generation on task completion.
     */
    @get:Inject
    abstract val testEventReporterFactory: TestEventReporterFactory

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
        val binaryResultsDir = binaryResultsDirectory.get()
        val htmlReportsDir = htmlReportsDirectory.get()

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

        var totalPass = 0
        var totalFail = 0
        var totalFileErrors = 0

        // Create the root Gradle test event reporter.  This emits live events to
        // the Tooling API (IntelliJ IDEA, etc.) and generates an HTML report when
        // the reporter is closed.  closeThrowsOnTestFailures=false because we
        // throw GradleException ourselves after the reporter is closed.
        testEventReporterFactory
            .createTestEventReporter(path, binaryResultsDir, htmlReportsDir, false)
            .use { rootReporter ->
                rootReporter.started(Instant.now())

                for (testFile in testFiles) {
                    logger.lifecycle("  Running ${testFile.name}")
                    globals.load(DebugLib())

                    val suiteName = testFile.nameWithoutExtension
                    val testCases = mutableListOf<LuaTestCase>()

                    // These arrays let the anonymous Lua-callback objects capture a mutable
                    // reference without violating Kotlin's "effectively-final" closure rule.
                    val testStartArr = arrayOfNulls<Instant>(1)
                    val currentTestReporterArr = arrayOfNulls<TestEventReporter>(1)

                    val suiteStart = Instant.now()
                    var fileError: String? = null
                    rootReporter.reportTestGroup(suiteName).use { suiteReporter ->
                        suiteReporter.started(suiteStart)

                        // _ktox_test_start(name) — called by ktox_test() BEFORE pcall(fn).
                        // Records an accurate start Instant and opens a per-test reporter.
                        globals["_ktox_test_start"] =
                            object : OneArgFunction() {
                                override fun call(nameVal: LuaValue): LuaValue {
                                    val start = Instant.now()
                                    testStartArr[0] = start
                                    val testReporter =
                                        suiteReporter.reportTest(
                                            nameVal.tojstring(),
                                            nameVal.tojstring(),
                                        )
                                    testReporter.started(start)
                                    currentTestReporterArr[0] = testReporter
                                    return LuaValue.NIL
                                }
                            }

                        // _ktox_test_reporter(name, passed, err) — called by ktox_test() AFTER
                        // pcall(fn) returns.  Closes the per-test reporter with the correct
                        // outcome and appends the result to testCases for JUnit XML output.
                        globals["_ktox_test_reporter"] =
                            object : VarArgFunction() {
                                override fun invoke(args: Varargs): Varargs {
                                    val name = args.arg(1).tojstring()
                                    val passed = args.arg(2).toboolean()
                                    val error =
                                        if (args.arg(3).isnil()) null else args.arg(3).tojstring()
                                    val end = Instant.now()
                                    val start = testStartArr[0] ?: end

                                    val testReporter = currentTestReporterArr[0]
                                    if (testReporter != null) {
                                        if (passed) {
                                            testReporter.succeeded(end)
                                        } else {
                                            val msg = error ?: "assertion failed"
                                            testReporter.failed(end, msg, msg)
                                        }
                                        testReporter.close()
                                        currentTestReporterArr[0] = null
                                    }

                                    testCases.add(
                                        LuaTestCase(
                                            name = name,
                                            passed = passed,
                                            error = error,
                                            startTime = start,
                                            endTime = end,
                                        ),
                                    )
                                    return LuaValue.NIL
                                }
                            }

                        try {
                            val source = testFile.readText()
                            globals.load(source, "@${testFile.name}").call()
                        } catch (e: LuaError) {
                            logger.error("Lua error in ${testFile.name}: ${e.message}")
                            val errMsg = e.message ?: "unknown error"
                            fileError = errMsg
                            totalFileErrors++
                            // Emit a synthetic "file error" test event so the suite
                            // failure is visible in IntelliJ / HTML report.
                            val errStart = Instant.now()
                            suiteReporter.reportTest("file error", "file error").use { tr ->
                                tr.started(errStart)
                                tr.failed(Instant.now(), errMsg, errMsg)
                            }
                        }

                        val fileFail = testCases.count { !it.passed }
                        val filePass = testCases.count { it.passed }
                        totalPass += filePass
                        totalFail += fileFail

                        if (fileFail > 0 || fileError != null) {
                            val msg = fileError ?: "$fileFail test(s) failed"
                            suiteReporter.failed(Instant.now(), msg, msg)
                        } else {
                            suiteReporter.succeeded(Instant.now())
                        }
                    }

                    val xmlFile = resultsDir.resolve("TEST-$suiteName.xml")
                    writeJUnitXml(xmlFile, suiteName, testCases, fileError, suiteStart)
                }

                logger.lifecycle(
                    "Lua tests: $totalPass passed, $totalFail failed" +
                        (if (totalFileErrors > 0) ", $totalFileErrors file error(s)" else ""),
                )
                val htmlIndex = htmlReportsDirectory.get().asFile.resolve("index.html")
                logger.lifecycle("HTML test report: ${htmlIndex.toURI()}")

                if (totalFail > 0 || totalFileErrors > 0) {
                    val msg =
                        "Lua tests failed: $totalFail assertion failure(s)" +
                            (if (totalFileErrors > 0) ", $totalFileErrors file error(s)" else "")
                    rootReporter.failed(Instant.now(), msg, msg)
                } else {
                    rootReporter.succeeded(Instant.now())
                }
            }

        if (totalFail > 0 || totalFileErrors > 0) {
            throw GradleException(
                "Lua tests failed: $totalFail assertion failure(s)" +
                    (if (totalFileErrors > 0) ", $totalFileErrors file error(s)" else ""),
            )
        }
    }

    /** Holds the result of a single `ktox_test()` invocation. */
    private data class LuaTestCase(
        val name: String,
        val passed: Boolean,
        val error: String?,
        val startTime: Instant,
        val endTime: Instant,
    ) {
        /** Elapsed wall-clock time in seconds, computed from Kotlin-side Instants. */
        val elapsedSeconds: Double
            get() = (endTime.toEpochMilli() - startTime.toEpochMilli()) / 1000.0
    }

    /** Writes a JUnit-compatible XML report for a single Lua test file. */
    private fun writeJUnitXml(
        outputFile: File,
        suiteName: String,
        testCases: List<LuaTestCase>,
        fileError: String?,
        suiteStart: Instant,
    ) {
        val failures = testCases.count { !it.passed }
        val errors = if (fileError != null) 1 else 0
        val tests = testCases.size + errors
        val totalTime = testCases.sumOf { it.elapsedSeconds }
        // Use suiteStart (the actual start of this test file's execution) and include
        // timezone offset for full ISO 8601 compatibility with JUnit consumers.
        val timestamp =
            ZonedDateTime
                .ofInstant(suiteStart, java.time.ZoneId.systemDefault())
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<testsuite name="${suiteName.xmlEscape()}" tests="$tests" """ +
                """failures="$failures" errors="$errors" """ +
                """time="${"%.3f".format(totalTime)}" timestamp="$timestamp">""",
        )

        for (tc in testCases) {
            sb.appendLine(
                """    <testcase name="${tc.name.xmlEscape()}" """ +
                    """classname="${suiteName.xmlEscape()}" time="${"%.3f".format(tc.elapsedSeconds)}">""",
            )
            if (!tc.passed) {
                val msg = tc.error?.xmlEscape() ?: "assertion failed"
                sb.appendLine("""        <failure message="$msg">$msg</failure>""")
            }
            sb.appendLine("    </testcase>")
        }

        if (fileError != null) {
            val msg = fileError.xmlEscape()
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
