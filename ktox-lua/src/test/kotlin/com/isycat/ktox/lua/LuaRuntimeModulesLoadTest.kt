package com.isycat.ktox.lua

import party.iroiro.luajava.Lua
import party.iroiro.luajava.LuaException
import party.iroiro.luajava.lua53.Lua53
import party.iroiro.luajava.luajit.LuaJit
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every lua file the build ships loads in the VMs its targets run on: LuaJIT 2.1 (the VM Dota runs, the 5.1 target) and
 * Lua 5.3 (the 5.3 target). A file is found beside ktox-lib.lua on the classpath, not listed, so a new one is held too;
 * the runtime library's modules ([KotlinToLuaTranspiler.runtimeLibraryModules]) are shipped as well, and held the same.
 *
 * ktox_uuid.lua used Lua 5.3's `&` and `|`, and LuaJIT refused the whole file: every program importing kotlin.uuid died
 * as it loaded, and no test had loaded the file in the VM a consumer runs.
 */
class LuaRuntimeModulesLoadTest {
    /** Each shipped module by the name it is required by, and its lua. */
    private val modules: List<Pair<String, String>> by lazy {
        val lib = File(checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua is not on the classpath" }.toURI())
        val beside =
            lib.parentFile
                .listFiles { f -> f.isFile && f.extension == "lua" }
                .orEmpty()
                .sortedBy { it.name }
                .map { it.nameWithoutExtension to it.readText() }
        beside + KotlinToLuaTranspiler.runtimeLibraryModules.toList()
    }

    private fun problemsIn(vm: Lua): List<String> =
        modules.mapNotNull { (name, text) ->
            val top = vm.top
            try {
                vm.load(text)
                null
            } catch (e: LuaException) {
                "$name: ${e.message}"
            } finally {
                vm.top = top
            }
        }

    @Test
    fun `every shipped lua file compiles in LuaJIT and in Lua 5_3`() {
        assertTrue(modules.size >= 9, "found only ${modules.map { it.first }}")
        assertTrue(modules.any { it.first.startsWith("com/isycat/ktox/runtime/") }, "the runtime library is shipped too")
        val problems = LuaJit().use { problemsIn(it).map { "LuaJIT: $it" } } + Lua53().use { problemsIn(it).map { "Lua 5.3: $it" } }
        assertTrue(problems.isEmpty(), "shipped lua that does not load:\n" + problems.joinToString("\n") { "  $it" })
    }

    @Test
    fun `ktox-lib and every module it requires run in LuaJIT`() {
        LuaJit().use { vm ->
            vm.openLibraries()
            for ((name, text) in modules) {
                vm.push(text)
                vm.setGlobal("__src")
                vm.run("package.preload['$name'] = assert(loadstring(__src, '@$name.lua'))")
            }
            val names = modules.map { it.first }.filter { it != "ktox-lib" && it != "ktox-test-lib" }
            vm.run(
                "require('ktox-lib')\n" +
                    names.joinToString("\n") { "ktox_require('$it')" } +
                    "\nrequire('ktox-test-lib')",
            )
        }
    }
}
