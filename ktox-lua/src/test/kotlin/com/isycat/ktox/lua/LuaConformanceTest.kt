package com.isycat.ktox.lua

import com.isycat.ktox.conformance.ConformanceCorpus
import com.isycat.ktox.conformance.ConformanceLedger
import com.isycat.ktox.conformance.ConformanceProgram
import org.junit.AfterClass
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import party.iroiro.luajava.Lua
import party.iroiro.luajava.LuaException
import party.iroiro.luajava.luajit.LuaJit
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every program of the conformance corpus (ktox-conformance), transpiled to lua and run in LuaJIT 2.1 - the VM Dota runs -
 * with the runtime files as they ship, answers what the same Kotlin answers on the JVM. No expected value is written by
 * hand: the corpus module compiles each program, and [ConformanceProgram.jvmAnswer] runs it.
 *
 * Two ratchets hold the rest, each a resource file that may only shrink:
 * - `conformance/lua-failing.txt` names the programs lua does not answer yet. A listed program must still fail (a fixed one
 *   leaves the list), and an unlisted one must pass: a regression cannot hide.
 * - `conformance/lua-unexecuted.txt` names the runtime functions no program executes. Every function the runtime defines
 *   is wrapped to record its calls; one no program reaches is a function whose behaviour nothing holds. A runtime
 *   function that is defined twice, whose second definition replaced the first, is one the corpus reaches only through
 *   the survivor, and the program exercising the other fails. The build's checkConformanceLedger holds the list to
 *   what every shard's JVM recorded, once the whole corpus ran.
 */
abstract class LuaConformanceTest(
    private val program: ConformanceProgram,
) {
    @Test
    fun `answers as the JVM answers`() {
        val expected = program.jvmAnswer
        val (answer, lua) = run(program)
        ran.add(program.id)
        val listed = program.id in failing
        if (listed) {
            assertTrue(
                answer != expected,
                "${program.id} now answers as the JVM does: take it off conformance/lua-failing.txt",
            )
            return
        }
        assertEquals(expected, answer, "${program.id} in LuaJIT:\n--- Kotlin:\n${program.text}\n--- lua:\n$lua")
    }

    companion object {
        private val failing: Set<String> by lazy { listed("/conformance/lua-failing.txt") }

        private val ran: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Every runtime function, as `name` or `table.name`. */
        private val defined: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val executed: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val tempDir: File by lazy { Files.createTempDirectory("ktox-lua-conformance").toFile().apply { deleteOnExit() } }

        /** The runtime modules emitted lua requires, as the build ships them. */
        private val runtimeModules: List<String> =
            listOf("ktox-lib", "ktox_math", "ktox_random", "ktox_uuid", "ktox_time", "ktox_datetime")

        private fun resource(name: String): String =
            checkNotNull(LuaConformanceTest::class.java.getResource(name)) { "$name is not on the test classpath" }.readText()

        private val REQUIRE = Regex("""ktox_require\("([A-Za-z0-9_/]+)"\)""")

        /** A reference to a companion module's global (`ktox_math.NaN`), by the module's name. */
        private val COMPANION_REFERENCE = Regex("""\b(ktox_math|ktox_random|ktox_uuid|ktox_time|ktox_datetime)[._:]""")

        private fun listed(name: String): Set<String> =
            (LuaConformanceTest::class.java.getResource(name)?.readText() ?: "")
                .lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .toSet()

        /** The transpiler of the shard this JVM runs ([ConformanceCorpus.writeShard]), and that shard's files. */
        private var shard: Pair<KotlinToLuaTranspiler, Map<String, File>>? = null

        /** [program] transpiled by its shard's transpiler, every file of the shard parsed into it before the first. */
        @Synchronized
        private fun transpile(program: ConformanceProgram): String {
            val current = shard?.takeIf { program.id in it.second } ?: run {
                // A shard's own: a session built over another shard's lowered trees is not one the frontend can redo.
                shard?.first?.close()
                val files = ConformanceCorpus.writeShard(ConformanceCorpus.shardOf(program), 1, File(tempDir, "shard"))
                val transpiler = KotlinToLuaTranspiler(classpath = ConformanceCorpus.transpilerClasspath)
                for (file in files.values) transpiler.parseFile(file)
                (transpiler to files).also { shard = it }
            }
            val file = current.second.getValue(program.id)
            return current.first.transpile(file, allSourceFiles = listOf(file))
        }

        /** The program's answer (or the error it died with) and the lua it ran. */
        private fun run(program: ConformanceProgram): Pair<String, String> {
            val lua =
                try {
                    transpile(program)
                } catch (e: Exception) {
                    return "!! transpile: ${e.message?.lineSequence()?.firstOrNull()}" to ""
                }
            // The harness loads every companion module before the program, to record their calls; a build loads only
            // what the program's lua requires. One the program reaches and never requires is a nil global in a build.
            val required = REQUIRE.findAll(lua).map { it.groupValues[1] }.toSet()
            val unrequired = COMPANION_REFERENCE.findAll(lua).map { it.groupValues[1] }.filterTo(sortedSetOf()) { it !in required }
            if (unrequired.isNotEmpty()) return "!! the program reaches ${unrequired.joinToString()} and never requires it" to lua
            LuaJit().use { vm ->
                vm.openLibraries()
                for (module in runtimeModules) {
                    vm.push(resource("/$module.lua"))
                    vm.setGlobal("__ktox_src_" + module.replace('-', '_'))
                }
                // The runtime library, as a build deploys it beside the program: required by the program's own lua.
                val library = KotlinToLuaTranspiler.runtimeLibraryModules
                vm.push(library.keys.joinToString("\n"))
                vm.setGlobal("__ktox_library_paths")
                library.values.forEachIndexed { i, text ->
                    vm.push(text)
                    vm.setGlobal("__ktox_library_$i")
                }
                vm.push(lua)
                vm.setGlobal("__ktox_program")
                return try {
                    vm.run(HARNESS)
                    vm.getGlobal("__ktox_defined")
                    defined.addAll(vm.toString(-1).orEmpty().lineSequence().filter { it.isNotEmpty() })
                    vm.getGlobal("__ktox_executed")
                    executed.addAll(vm.toString(-1).orEmpty().lineSequence().filter { it.isNotEmpty() })
                    vm.getGlobal("__ktox_answer")
                    vm.toString(-1).orEmpty() to lua
                } catch (e: LuaException) {
                    "!! ${e.message}" to lua
                }
            }
        }

        /**
         * What this JVM ran, and the runtime functions defined and executed, for the build's checkConformanceLedger: a
         * shard holds a part of the corpus, and only the union of every shard answers for the runtime.
         */
        @JvmStatic
        @AfterClass
        fun `record what this JVM ran for the unexecuted ledger`() {
            ConformanceLedger.record("lua", ran, defined, executed)
        }

        /**
         * Loads the runtime as the program's own `require`s would, wraps every function it defined to record its calls,
         * then runs the program and asks `probe()`. A ktox exception is reported by its type and message.
         */
        private val HARNESS =
            """
            local traceback = debug.traceback
            local before = {}
            for k in pairs(_G) do before[k] = true end
            for _, m in ipairs({"ktox-lib", "ktox_math", "ktox_random", "ktox_uuid", "ktox_time", "ktox_datetime"}) do
                package.preload[m] = assert(loadstring(_G["__ktox_src_" .. m:gsub("-", "_")], "@" .. m .. ".lua"))
            end
            do
                local i = 0
                for path in string.gmatch(__ktox_library_paths, "[^\n]+") do
                    package.preload[path] = assert(loadstring(_G["__ktox_library_" .. i], "@" .. path .. ".lua"))
                    i = i + 1
                end
            end
            require("ktox-lib")
            for _, m in ipairs({"ktox_math", "ktox_random", "ktox_uuid", "ktox_time", "ktox_datetime"}) do
                ktox_require(m)
            end
            for path in string.gmatch(__ktox_library_paths, "[^\n]+") do
                ktox_require(path)
            end
            local executed, defined = {}, {}
            local function wrap(name, f)
                defined[#defined + 1] = name
                return function(...)
                    executed[name] = true
                    return f(...)
                end
            end
            -- ktox_originalTraceback is the VM's own debug.traceback, which the first module to register its source map
            -- (the runtime library's, loaded above) saves: no function of the runtime's.
            for k, v in pairs(_G) do
                if not before[k] and type(k) == "string" and k:sub(1, 8) ~= "__ktox_s" and k:sub(1, 14) ~= "__ktox_library"
                    and k ~= "__ktox_program" and k ~= "ktox_originalTraceback" then
                    if type(v) == "function" then
                        _G[k] = wrap(k, v)
                    elseif type(v) == "table" and k:sub(1, 5) == "ktox_" then
                        for fk, fv in pairs(v) do
                            if type(fk) == "string" and type(fv) == "function" and fk:sub(1, 2) ~= "__" then
                                v[fk] = wrap(k .. "." .. fk, fv)
                            end
                        end
                    end
                end
            end
            __ktox_defined = table.concat(defined, "\n")
            local ok, answer = xpcall(function()
                assert(loadstring(__ktox_program, "@Program.lua"))()
                return tostring(probe())
            end, function(e)
                -- A handler that fails is LuaJIT's "error in error handling", which hides the error: every step here is
                -- protected, and the traceback is the VM's own (ktox's sourcemap support replaces debug.traceback).
                local ok, text = pcall(function()
                    if type(e) == "table" then
                        return tostring(rawget(e, "__ktox_exception") or "error") .. ": " .. tostring(rawget(e, "message"))
                    end
                    return tostring(e)
                end)
                local _, stack = pcall(traceback)
                return "!! " .. (ok and text or "an error") .. "\n" .. tostring(stack)
            end)
            local names = {}
            for k in pairs(executed) do names[#names + 1] = k end
            __ktox_executed = table.concat(names, "\n")
            __ktox_answer = answer
            """.trimIndent()
    }
}

/** Shard 0 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class LuaConformanceTest0(
    program: ConformanceProgram,
) : LuaConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(0).map { arrayOf<Any>(it) }
    }
}

/** Shard 1 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class LuaConformanceTest1(
    program: ConformanceProgram,
) : LuaConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(1).map { arrayOf<Any>(it) }
    }
}

/** Shard 2 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class LuaConformanceTest2(
    program: ConformanceProgram,
) : LuaConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(2).map { arrayOf<Any>(it) }
    }
}

/** Shard 3 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class LuaConformanceTest3(
    program: ConformanceProgram,
) : LuaConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(3).map { arrayOf<Any>(it) }
    }
}
