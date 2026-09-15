package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.cpp.toolchain.ZigToolchain
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(
    because = "Executes a compiled binary whose side-effects are not captured as task outputs",
)
abstract class RunCppTask : DefaultTask() {
    @get:Internal
    abstract val binaryDirectory: DirectoryProperty

    @TaskAction
    fun run() {
        val binaryDir =
            binaryDirectory.orNull?.asFile ?: run {
                logger.warn("No C++ binary directory configured — skipping runCpp.")
                return
            }
        // compileCpp links `program.exe` on Windows, and looking for a bare `program` there never found it.
        val binary = ZigToolchain.programFile(binaryDir, "program")
        if (!binary.exists()) {
            logger.warn(
                "Compiled binary not found at ${binary.absolutePath}. " +
                    "Set `kotlinToCpp { mainFunction.set(\"...\") }` and run ./gradlew compileCpp first.",
            )
            return
        }

        logger.lifecycle("Running: ${binary.absolutePath}")
        val process =
            ProcessBuilder(binary.absolutePath)
                .redirectErrorStream(true)
                .start()

        // Read all output on the current thread; this is safe because redirectErrorStream(true)
        // merges stdout/stderr into a single stream, so there is no second un-consumed stream
        // that could cause the process to block and deadlock.
        process.inputStream.bufferedReader().forEachLine { line ->
            logger.lifecycle(line)
        }

        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("C++ program exited with code $exitCode")
        }
    }
}
