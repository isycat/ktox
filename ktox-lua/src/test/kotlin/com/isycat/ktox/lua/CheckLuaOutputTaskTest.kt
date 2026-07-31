package com.isycat.ktox.lua

import com.isycat.ktox.lua.gradle.CheckLuaOutputTask
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The emitted-output compile check: every `.lua` under the output dir must LOAD under LuaJ. This is
 * the build-time guarantee for the bug class where output transpiles cleanly but a Lua VM rejects it
 * (invalid statement shapes, operators from a newer Lua than the target, truncated files).
 */
class CheckLuaOutputTaskTest {
    private fun taskFor(dir: File): CheckLuaOutputTask {
        val project = ProjectBuilder.builder().build()
        val task = project.tasks.register("checkLuaOutputTest", CheckLuaOutputTask::class.java).get()
        task.luaDirectory.set(dir)
        return task
    }

    @Test
    fun `valid lua passes, including nested files`() {
        val dir = Files.createTempDirectory("check-lua-ok").toFile()
        try {
            File(dir, "a.lua").writeText("local x = 1\nfunction f() return x + 1 end\n")
            File(dir, "sub").mkdirs()
            File(dir, "sub/b.lua").writeText("return { key = \"value\" }\n")
            taskFor(dir).check()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `invalid lua fails naming the file`() {
        val dir = Files.createTempDirectory("check-lua-bad").toFile()
        try {
            File(dir, "good.lua").writeText("local x = 1\n")
            // `return x = y` is the real emitted-shape bug this guards against.
            File(dir, "bad.lua").writeText("function f()\n    return x = 5\nend\n")
            val e = assertFailsWith<GradleException> { taskFor(dir).check() }
            assertTrue("bad.lua" in e.message.orEmpty(), "the failing file must be named: ${e.message}")
            assertTrue("good.lua" !in e.message.orEmpty(), "passing files must not be listed: ${e.message}")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a return ahead of a continue label is rejected (return must end its block)`() {
        // KTOX-ISSUES #211: the emitted shape a loop with BOTH `continue` and an early `return`
        // used to produce. `do return end` is the legal form and must still pass.
        val dir = Files.createTempDirectory("check-lua-goto").toFile()
        try {
            val loop = { ret: String -> "function f(xs)\nfor _, x in ipairs(xs) do\ngoto continue\n$ret\n::continue::\nend\nend\n" }
            File(dir, "wrapped.lua").writeText(loop("do return x end"))
            taskFor(dir).check()
            File(dir, "bare.lua").writeText(loop("return x"))
            val e = assertFailsWith<GradleException> { taskFor(dir).check() }
            assertTrue("bare.lua" in e.message.orEmpty(), "the failing file must be named: ${e.message}")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `lua 5_3 bitwise operators are rejected (LuaJIT targets have no such syntax)`() {
        val dir = Files.createTempDirectory("check-lua-53").toFile()
        try {
            File(dir, "bitwise.lua").writeText("local function band(a, b) return a & b end\n")
            assertFailsWith<GradleException> { taskFor(dir).check() }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `plugin registers checkLuaOutput on the check lifecycle`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("java")
        project.plugins.apply(KotlinToLuaPlugin::class.java)
        val check = project.tasks.getByName("check")
        assertTrue(
            check.dependsOn.any { it == "checkLuaOutput" },
            "check must depend on checkLuaOutput",
        )
    }
}
