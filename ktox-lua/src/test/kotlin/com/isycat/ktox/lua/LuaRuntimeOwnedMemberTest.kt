package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A call to a member of a class the RUNTIME provides — the JDK's behind a Kotlin alias (`HashMap`,
 * `ArrayList`, `StringBuilder`) or the standard library's (`MutableMap`, `MutableList`, `Random`) —
 * keeps the runtime's face whatever the member's overloads: it lowers to the ktox helper it always
 * lowered to, never to a descriptor-suffixed name.
 *
 * `java.util.HashMap` declares `remove(Object)` beside `remove(Object, Object)`, so the frontend's
 * slot space calls `remove` contested, and `scripted.remove(unitName)` emitted
 * `self.scripted:remove_K(unitName)` — a nil method on the plain table the runtime's map is, silent
 * at transpile time (the live addon's QuestNpcs shape). Executed under LuaJ so the helper is seen
 * to run, not merely to be named.
 */
class LuaRuntimeOwnedMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-runtime-owned-member").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        // The runtime module a `ktox_require("ktox_random")` would load in-engine.
        if (lua.contains("ktox_require(\"ktox_random\")")) {
            val random = checkNotNull(javaClass.getResource("/ktox_random.lua")) { "ktox_random.lua not on classpath" }
            globals.load(random.readText(), "ktox_random.lua").call()
        }
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    private fun probe(source: String): Pair<String, String> {
        val lua = transpile(source)
        val got = runCatching { run(lua) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$lua", it) }
        return lua to got
    }

    @Test
    fun `HashMap remove on a class field lowers to the runtime's removeKey`() {
        val (lua, got) =
            probe(
                """
                class Npcs {
                    private val scripted = HashMap<String, String>()

                    fun converse(unitName: String, promptId: String) {
                        scripted[unitName] = promptId
                    }

                    fun endScript(unitName: String): String? = scripted.remove(unitName)

                    fun owns(unitName: String): Boolean = scripted.containsKey(unitName)
                }

                fun probe(): String {
                    val npcs = Npcs()
                    npcs.converse("tinker", "greet")
                    val ended = npcs.endScript("tinker")
                    return (ended ?: "-") + " " + npcs.owns("tinker") + " " + (npcs.endScript("tinker") ?: "-")
                }
                """,
            )
        assertEquals("greet false -", got, lua)
        assertContains(lua, "ktox_removeKey(self.scripted, unitName)", message = "the JDK member keeps the runtime's helper:\n$lua")
    }

    @Test
    fun `MutableMap remove and the MutableList faces keep their helpers`() {
        val (lua, got) =
            probe(
                """
                fun probe(): String {
                    val m: MutableMap<String, Int> = mutableMapOf("a" to 1, "b" to 2)
                    val removed = m.remove("a")
                    val l = mutableListOf("a", "b", "c")
                    val gone = l.remove("b")
                    val first = l.removeAt(0)
                    l.add("d")
                    l.add(0, "z")
                    return "" + removed + " " + m.size + " " + m.containsKey("a") + " | " + gone + " " + first + " " + l.joinToString(",")
                }
                """,
            )
        assertEquals("1 1 false | true a z,c,d", got, lua)
        assertContains(lua, "ktox_removeKey(m, \"a\")", message = lua)
        assertContains(lua, "ktox_removeAt(l, 0)", message = lua)
        assertContains(lua, "ktox_add(l, 0, \"z\")", message = lua)
    }

    @Test
    fun `ArrayList add, add at index and remove lower to the list helpers`() {
        val (lua, got) =
            probe(
                """
                fun probe(): String {
                    val l = ArrayList<String>()
                    l.add("a")
                    l.add("b")
                    l.add(0, "z")
                    val removed = l.remove("a")
                    return "" + removed + " " + l.joinToString(",") + " " + l.size
                }
                """,
            )
        assertEquals("true z,b 2", got, lua)
        assertContains(lua, "ktox_add(l, 0, \"z\")", message = "java.util.ArrayList.add(int, E) keeps the runtime's helper:\n$lua")
        assertTrue(!lua.contains("add_Int"), "no descriptor suffix on a JDK member:\n$lua")
    }

    @Test
    fun `String substring overloads lower to the string helper`() {
        val (lua, got) =
            probe(
                """
                fun probe(): String {
                    val s = "hello world"
                    return s.substring(6) + "|" + s.substring(0, 5)
                }
                """,
            )
        assertEquals("world|hello", got, lua)
        assertContains(lua, "ktox_substring(s, 6)", message = lua)
        assertContains(lua, "ktox_substring(s, 0, 5)", message = lua)
    }

    @Test
    fun `the stdlib Random object's overloaded nextInt keeps its lowering`() {
        val (lua, got) =
            probe(
                """
                import kotlin.random.Random

                fun probe(): String = "" + Random.nextInt(1, 2)
                """,
            )
        assertEquals("1", got, lua)
        assertContains(lua, "ktox_random.nextInt(1, 2)", message = "a compiled stdlib class is the runtime's:\n$lua")
    }

    /**
     * `StringBuilder` has no lowering in this target (the constructor emits a nil `StringBuilder:new()`),
     * so only the emitted face is asserted: `java.lang.StringBuilder.append` has a dozen overloads,
     * and every one of them keeps the runtime's name.
     */
    @Test
    fun `StringBuilder append overloads keep the runtime's name`() {
        val lua =
            transpile(
                """
                fun probe(): String {
                    val sb = StringBuilder()
                    sb.append("x")
                    sb.append(1)
                    return sb.toString()
                }
                """,
            )
        assertContains(lua, "sb:append(\"x\")", message = lua)
        assertContains(lua, "sb:append(1)", message = lua)
        assertTrue(!lua.contains("append_"), "no descriptor suffix on a JDK member:\n$lua")
    }
}
