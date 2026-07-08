package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.gradle.CheckCppOutputTask
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The emitted-output syntax check for C++: every `.hpp` under the output dir must pass
 * `-fsyntax-only`. Compiler-optional (skips without g++/clang++) — the checks themselves run only
 * when a compiler is present on the build machine.
 */
class CheckCppOutputTaskTest {
    private fun taskFor(dir: File): CheckCppOutputTask {
        val project = ProjectBuilder.builder().build()
        val task = project.tasks.register("checkCppOutputTest", CheckCppOutputTask::class.java).get()
        task.cppDirectory.set(dir)
        task.cppStandard.set("c++17")
        return task
    }

    @Test
    fun `valid cpp passes and invalid cpp fails naming the file`() {
        assumeTrue("no C++ compiler on PATH — skipping", CppOutputChecker.compiler != null)
        val dir = Files.createTempDirectory("check-cpp").toFile()
        try {
            File(dir, "good.hpp").writeText("#pragma once\nint add(int a, int b) { return a + b; }\n")
            taskFor(dir).check()

            File(dir, "bad.hpp").writeText("#pragma once\nint broken( { return; }\n")
            val e = assertFailsWith<GradleException> { taskFor(dir).check() }
            assertTrue("bad.hpp" in e.message.orEmpty(), "the failing file must be named: ${e.message}")
            assertTrue("good.hpp" !in e.message.orEmpty(), "passing files must not be listed: ${e.message}")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `plugin registers checkCppOutput on the check lifecycle`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("java")
        project.plugins.apply(KotlinToCppPlugin::class.java)
        val check = project.tasks.getByName("check")
        assertTrue(
            check.dependsOn.any { it == "checkCppOutput" },
            "check must depend on checkCppOutput",
        )
    }
}
