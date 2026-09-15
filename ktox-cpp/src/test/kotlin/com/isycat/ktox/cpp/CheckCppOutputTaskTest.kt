package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.gradle.CheckCppOutputTask
import com.isycat.ktox.cpp.gradle.CompileCppTask
import com.isycat.ktox.cpp.toolchain.UnpackZigTask
import com.isycat.ktox.cpp.toolchain.ZigToolchain
import org.gradle.api.GradleException
import org.gradle.api.tasks.TaskProvider
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The emitted-output syntax check for C++: every `.hpp` under the output dir must pass
 * `zig c++ -fsyntax-only`, with the Zig release Gradle supplies. It always runs.
 */
class CheckCppOutputTaskTest {
    private fun taskFor(dir: File): CheckCppOutputTask {
        val project = ProjectBuilder.builder().build()
        val task = project.tasks.register("checkCppOutputTest", CheckCppOutputTask::class.java).get()
        task.cppDirectory.set(dir)
        task.cppStandard.set("c++20")
        task.toolchainVersion.set(CppExecutionHarness.requiredProperty("ktox.zig.version"))
        task.toolchainDirectory.set(File(CppExecutionHarness.requiredProperty("ktox.zig.dir")))
        task.toolchainCacheDirectory.set(File(CppExecutionHarness.requiredProperty("ktox.zig.cache")))
        return task
    }

    @Test
    fun `valid cpp passes and invalid cpp fails naming the file`() {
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

    @Test
    fun `the plugin compiles with the Zig release Gradle resolves, not a compiler on the machine`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("java")
        project.plugins.apply(KotlinToCppPlugin::class.java)
        val unpack = project.tasks.named(ZigToolchain.UNPACK_TASK, UnpackZigTask::class.java).get()
        val release = project.configurations.getByName("ktoxZig").allDependencies.single()
        assertEquals("org.ziglang:zig:${ZigToolchain.VERSION}", "${release.group}:${release.name}:${release.version}")
        val zigDir = unpack.toolchainDirectory.get().asFile
        val check = project.tasks.named("checkCppOutput", CheckCppOutputTask::class.java).get()
        val compile = project.tasks.named("compileCpp", CompileCppTask::class.java).get()
        for (task in listOf(check, compile)) {
            assertTrue(
                task.dependsOn.any { (it as? TaskProvider<*>)?.name == ZigToolchain.UNPACK_TASK },
                "${task.name} must depend on ${ZigToolchain.UNPACK_TASK}",
            )
        }
        assertEquals(zigDir, check.toolchainDirectory.get().asFile)
        assertEquals(zigDir, compile.toolchainDirectory.get().asFile)
        assertEquals(ZigToolchain.VERSION, check.toolchainVersion.get())
    }
}
