package com.isycat.ktox.js.gradle

import com.isycat.ktox.js.JsOutputChecker
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Syntax-checks EVERY `.js` file in the output directory on V8 (parse only, nothing executes). Catches emitted output
 * that transpiled cleanly but cannot actually be parsed by a JS engine: invalid statement shapes, keywords leaking
 * from Kotlin (`a and b`), truncated files. Fails the build listing every offending file and its parse error.
 *
 * The engine is the V8 Gradle supplies ([com.isycat.ktox.js.engine.V8Engine]) at the version Valve's Panorama runs,
 * never a tool found on the machine. Without it the check fails; it does not skip.
 *
 * Task id: `checkJsOutput` (wired into `check`).
 */
@DisableCachingByDefault(because = "fast local parse check")
abstract class CheckJsOutputTask : DefaultTask() {
    /** The transpiler's output directory (every `.js` beneath it is checked). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val jsDirectory: DirectoryProperty

    /** The unpacked V8 build the files are parsed with ([com.isycat.ktox.js.engine.V8Engine.UNPACK_TASK]'s output). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val engineDirectory: DirectoryProperty

    /** Whether the files are ES modules (`import`/`export`) rather than scripts. */
    @get:Input
    abstract val modules: Property<Boolean>

    /**
     * Success marker: a task with no declared output is NEVER up-to-date, so this check
     * re-ran (seconds of parsing across every file) on every build — including
     * no-op builds. The marker makes gradle skip it while its inputs are unchanged.
     */
    @get:OutputFile
    abstract val markerFile: RegularFileProperty

    init {
        markerFile.convention(project.layout.buildDirectory.file("ktox/checkJsOutput.ok"))
    }

    @TaskAction
    fun check() {
        val dir = jsDirectory.get().asFile
        if (!dir.isDirectory) {
            logger.info("[ktox] checkJsOutput: no output directory at $dir — nothing to check")
            return
        }
        val files = dir.walkTopDown().filter { it.isFile && it.extension == "js" }.toList()
        val failures = JsOutputChecker.check(engineDirectory.get().asFile, files, modules.get())
        if (failures.isNotEmpty()) {
            throw GradleException(
                "checkJsOutput: ${failures.size} of ${files.size} emitted JS file(s) failed to parse:\n" +
                    failures.entries.joinToString("\n") { (file, error) -> "  - ${file.relativeTo(dir).path}: $error" },
            )
        }
        markerFile.get().asFile.apply {
            parentFile?.mkdirs()
            writeText("checked=${files.size}\n")
        }
        logger.lifecycle("[ktox] checkJsOutput: ${files.size} JS file(s) parse clean")
    }
}
