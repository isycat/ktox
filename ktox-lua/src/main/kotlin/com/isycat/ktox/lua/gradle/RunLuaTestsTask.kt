package com.isycat.ktox.lua.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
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
 * Test files are discovered from [luaTestDirectory] (default: `src/lua-test`).
 * Each `.lua` file in that directory is executed in a shared LuaJ environment
 * that already has `ktox-test-lib.lua` loaded, providing `ktox_test()`,
 * `ktox_assert_eq()`, `ktox_assert_true()`, etc.
 *
 * The task fails if any `ktox_test()` assertion fails or if a test file throws
 * an uncaught error.
 *
 * Configure the test directory via the `kotlinToLua` extension:
 * ```kotlin
 * kotlinToLua {
 *     luaTestDirectory.set(layout.projectDirectory.dir("lua-tests"))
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
     * Defaults to `src/lua-test` relative to the project directory.
     * If the directory does not exist the task is skipped silently.
     */
    @get:Internal
    abstract val luaTestDirectory: DirectoryProperty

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

        // Run every test file in the shared environment.
        var fileErrors = 0
        for (testFile in testFiles) {
            logger.lifecycle("  Running ${testFile.name}")
            globals.load(DebugLib())
            try {
                val source = testFile.readText()
                globals.load(source, "@${testFile.name}").call()
            } catch (e: LuaError) {
                logger.error("Lua error in ${testFile.name}: ${e.message}")
                fileErrors++
            }
        }

        // Read accumulated pass/fail counts set by ktox-test-lib.lua.
        val pass = globals.get("_ktox_tests_pass").toint()
        val fail = globals.get("_ktox_tests_fail").toint()

        logger.lifecycle(
            "Lua tests: $pass passed, $fail failed" +
                (if (fileErrors > 0) ", $fileErrors file error(s)" else ""),
        )

        if (fail > 0 || fileErrors > 0) {
            throw GradleException(
                "Lua tests failed: $fail assertion failure(s)" +
                    (if (fileErrors > 0) ", $fileErrors file error(s)" else ""),
            )
        }
    }
}
