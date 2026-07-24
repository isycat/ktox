package com.isycat.ktox.js.gradle

import com.isycat.ktox.js.JsOutputChecker
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Syntax-checks EVERY `.js` file in the output directory with `node --check` (parse only, nothing
 * executes). Catches emitted output that transpiled cleanly but cannot actually be parsed by a JS
 * engine: invalid statement shapes, keywords leaking from Kotlin (`a and b`), truncated files.
 * Fails the build listing every offending file and its parse error.
 *
 * ktox bundles no JS engine, so this uses the system `node` when available and SKIPS with an info
 * message otherwise — the check is best-effort insurance, not a hard toolchain requirement.
 *
 * Task id: `checkJsOutput` (wired into `check`).
 */
@DisableCachingByDefault(because = "fast local parse check; depends on the system node")
abstract class CheckJsOutputTask : DefaultTask() {
    /** The transpiler's output directory (every `.js` beneath it is checked). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val jsDirectory: DirectoryProperty

    /**
     * Success marker: a task with no declared output is NEVER up-to-date, so this check
     * re-ran (seconds of `node --check` across every file) on every build — including
     * no-op builds. The marker makes gradle skip it while [jsDirectory] is unchanged.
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
        if (!JsOutputChecker.nodeAvailable) {
            logger.info("[ktox] checkJsOutput: no `node` on PATH — skipping the emitted-JS syntax check")
            return
        }
        val failures = mutableListOf<String>()
        var checked = 0
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "js" }
            .forEach { file ->
                checked++
                JsOutputChecker.checkFile(file)?.let { error ->
                    failures += "${file.relativeTo(dir).path}: $error"
                }
            }
        if (failures.isNotEmpty()) {
            throw GradleException(
                "checkJsOutput: ${failures.size} of $checked emitted JS file(s) failed to parse:\n" +
                    failures.joinToString("\n") { "  - $it" },
            )
        }
        markerFile.get().asFile.apply {
            parentFile?.mkdirs()
            writeText("checked=$checked\n")
        }
        logger.lifecycle("[ktox] checkJsOutput: $checked JS file(s) parse clean")
    }
}
