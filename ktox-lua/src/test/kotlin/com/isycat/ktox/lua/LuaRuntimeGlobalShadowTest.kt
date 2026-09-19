package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Kotlin local named like a Lua global the emitted code calls, EXECUTED under LuaJ.
 *
 * `ipairs`, `type`, `error`, `pcall`, `rawequal`, `setmetatable`, `table` and friends are not Kotlin words, so a
 * program may name a local after any of them - and emitted code reads them as FREE names right there in the user's
 * own scope: a plain `for (x in xs)` becomes `for _, x in ipairs(xs)`, `x is String` becomes `type(x) == "string"`,
 * a throw becomes `error(...)`. The local shadowed the runtime the emitted line was calling, and the module loaded
 * and then died on "attempt to call number".
 *
 * Core renames such a local for every target ([com.isycat.ktox.core.KotlinMetadata.RESERVED_LOCAL_NAMES]); which
 * names those are is held to what the emitters write by TargetRuntimeGlobalsAreReservedTest.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class LuaRuntimeGlobalShadowTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-global-shadow").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    private fun shadowed(): String {
        val ipairs = 2
        val type = "t"
        val rawequal = 3
        val table = 4
        val items = listOf("a", "b")
        var joined = ""
        for (item in items) joined += item
        val any: Any = "s"
        val isString = any is String
        val left = items
        val same = left === items
        return "$joined,$isString,$same,${items.joinToString("-")},$ipairs,$type,$rawequal,$table"
    }

    private fun thrownThrough(): String {
        val error = "e"
        val pcall = 7
        return try {
            throw IllegalStateException("boom")
        } catch (e: IllegalStateException) {
            "${e.message},$error,$pcall"
        }
    }

    private fun shadowedParameters(
        setmetatable: Int,
        getmetatable: Int,
    ): String {
        val pairs = mapOf("k" to setmetatable + getmetatable)
        var total = 0
        for ((_, v) in pairs) total += v
        return "$total,$setmetatable,$getmetatable"
    }

    private enum class Kind { FIRST, SECOND }

    private data class Node(
        val type: Kind,
        val error: Int,
    ) {
        fun describe(): String = "$type/$error"
    }

    @Test
    fun `a property named like a lua global keeps its name`() {
        // A MEMBER is reached through its owner, so it never shadows anything and never renames. The rename's
        // fallback for nodes the frontend never analyzed counted a constructor `val` as a local, so a read it did
        // not analyze renamed while the property did not. An ENUM property is how that happens in practice: the
        // enum string form is rewritten into a `__ktox_name` read long after the file was analyzed, and pocket2's
        // UGraphNode.toString went out reading an undefined `type_` (caught in its staged output, not by a test).
        assertEquals(
            Node(Kind.FIRST, 1).describe() + ";" + Node(Kind.SECOND, 2),
            runProbe(
                """
                enum class Kind { FIRST, SECOND }

                data class Node(val type: Kind, val error: Int) {
                    fun describe(): String = "${'$'}type/${'$'}error"
                }

                fun probe(): String = Node(Kind.FIRST, 1).describe() + ";" + Node(Kind.SECOND, 2)
                """,
            ),
        )
    }

    private fun stdlibCallBesideLocal(): String {
        val error = "e"
        val require = 1
        return try {
            error("boom")
        } catch (e: IllegalStateException) {
            "${e.message},$error,$require"
        }
    }

    @Test
    fun `a local named error does not rename Kotlin's own error call`() {
        // `error` and `require` are Kotlin's OWN stdlib functions as well as Lua globals. A local of that name
        // shadows neither in Kotlin - a call still resolves to the function - so the rename must follow what each
        // reference RESOLVES to, not its spelling. Renaming the call site with the local would have thrown nothing.
        assertEquals(
            stdlibCallBesideLocal(),
            runProbe(
                """
                fun stdlibCallBesideLocal(): String {
                    val error = "e"
                    val require = 1
                    return try {
                        error("boom")
                    } catch (e: IllegalStateException) {
                        "${'$'}{e.message},${'$'}error,${'$'}require"
                    }
                }

                fun probe(): String = stdlibCallBesideLocal()
                """,
            ),
        )
    }

    @Test
    fun `locals named like the lua globals the emitted code calls`() {
        assertEquals(
            shadowed(),
            runProbe(
                """
                fun shadowed(): String {
                    val ipairs = 2
                    val type = "t"
                    val rawequal = 3
                    val table = 4
                    val items = listOf("a", "b")
                    var joined = ""
                    for (item in items) joined += item
                    val any: Any = "s"
                    val isString = any is String
                    val left = items
                    val same = left === items
                    return "${'$'}joined,${'$'}isString,${'$'}same,${'$'}{items.joinToString("-")}," +
                        "${'$'}ipairs,${'$'}type,${'$'}rawequal,${'$'}table"
                }

                fun probe(): String = shadowed()
                """,
            ),
        )
    }

    @Test
    fun `a local named error next to a throw`() {
        assertEquals(
            thrownThrough(),
            runProbe(
                """
                fun thrownThrough(): String {
                    val error = "e"
                    val pcall = 7
                    return try {
                        throw IllegalStateException("boom")
                    } catch (e: IllegalStateException) {
                        "${'$'}{e.message},${'$'}error,${'$'}pcall"
                    }
                }

                fun probe(): String = thrownThrough()
                """,
            ),
        )
    }

    @Test
    fun `parameters named like lua globals`() {
        assertEquals(
            shadowedParameters(1, 2),
            runProbe(
                """
                fun shadowedParameters(setmetatable: Int, getmetatable: Int): String {
                    val pairs = mapOf("k" to setmetatable + getmetatable)
                    var total = 0
                    for ((_, v) in pairs) total += v
                    return "${'$'}total,${'$'}setmetatable,${'$'}getmetatable"
                }

                fun probe(): String = shadowedParameters(1, 2)
                """,
            ),
        )
    }
}
