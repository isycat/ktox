package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The INSERTION-ORDER contract of the lua map lowering END TO END — the Kotlin source is TRANSPILED
 * and the emitted lua is EXECUTED under LuaJ with ktox-lib.lua loaded, with every expected value
 * produced by calling the REAL Kotlin stdlib in the test JVM.
 *
 * Kotlin's mapOf/mutableMapOf are LinkedHashMaps, so EVERY iteration face observes insertion order;
 * the `{[k] = v}` literal put every entry in a lua table's HASH part, so every face walked pairs()
 * order instead — `mapOf("b" to 1, "a" to 2, "c" to 3).keys.joinToString(",")` answered whatever
 * the hash happened to say, silently, and differently across runtimes. The ordered map keeps its
 * key list in the METATABLE (ktox_mapOf / ktox_mpairs), so the raw table stays wire-plain; these
 * cases pin that every order-observable face actually reads it.
 */
class LuaMapOrderRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-map-order").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** How Kotlin's answer reads once lua has `tostring`ed it. */
    private fun expected(v: Any?): String =
        when (v) {
            null -> "nil"
            is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toInt().toString() else v.toString()
            else -> v.toString()
        }

    /**
     * Transpiles one zero-argument Kotlin function per case and asserts, under LuaJ, that the emitted
     * lua answers what Kotlin answered. [prelude] carries shared Kotlin declarations.
     */
    private fun assertKotlinParity(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        val kotlin =
            prelude + "\n" +
                cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val lua = transpile(kotlin)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        // `require("ktox-lib")` cannot resolve in this harness — the lib is already loaded above.
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        for ((i, case) in cases.withIndex()) {
            val (expr, kotlinAnswer) = case
            val actual =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! ${it.message}" }
            assertEquals(expected(kotlinAnswer), actual, "`$expr` must answer what Kotlin answers\n\n$lua")
        }
    }

    private val m = mapOf("b" to 1, "a" to 2, "c" to 3)
    private val mSrc = """mapOf("b" to 1, "a" to 2, "c" to 3)"""

    @Test
    fun `construction and the direct read faces iterate in insertion order`() {
        assertKotlinParity(
            listOf(
                // The catalogue repro: hash order said anything but b,a,c.
                "$mSrc.keys.joinToString(\",\")" to m.keys.joinToString(","),
                "$mSrc.values.joinToString(\",\")" to m.values.joinToString(","),
                "$mSrc.entries.joinToString(\",\") { it.key }" to m.entries.joinToString(",") { it.key },
                "$mSrc.toList().joinToString(\",\") { it.first }" to m.toList().joinToString(",") { it.first },
                // Duplicate keys: FIRST key's position, LAST value — LinkedHashMap's contract.
                """mapOf("b" to 1, "a" to 2, "b" to 9).keys.joinToString(",")""" to
                    mapOf("b" to 1, "a" to 2, "b" to 9).keys.joinToString(","),
                """mapOf("b" to 1, "a" to 2, "b" to 9)["b"]""" to mapOf("b" to 1, "a" to 2, "b" to 9)["b"],
                // A map's toString prints in insertion order too ("{b=1, a=2, c=3}").
                "\"\${$mSrc}\"" to "$m",
                "\"\${emptyMap<String, Int>()}\"" to "${emptyMap<String, Int>()}",
            ),
        )
    }

    @Test
    fun `every iteration face walks insertion order`() {
        assertKotlinParity(
            listOf(
                "forInDestructured()" to m.entries.joinToString(",") { "${it.key}=${it.value}" },
                "forInEntries()" to m.entries.joinToString(",") { it.key },
                "forEachOrder()" to m.entries.joinToString(",") { it.key },
                "$mSrc.map { it.key }.joinToString(\",\")" to m.map { it.key }.joinToString(","),
                "$mSrc.filter { it.value > 1 }.keys.joinToString(\",\")" to
                    m.filter { it.value > 1 }.keys.joinToString(","),
                "$mSrc.mapValues { it.value + 1 }.keys.joinToString(\",\")" to
                    m.mapValues { it.value + 1 }.keys.joinToString(","),
                "$mSrc.mapValues { it.value + 1 }.values.joinToString(\",\")" to
                    m.mapValues { it.value + 1 }.values.joinToString(","),
                "$mSrc.mapKeys { it.key + \"!\" }.keys.joinToString(\",\")" to
                    m.mapKeys { it.key + "!" }.keys.joinToString(","),
                "$mSrc.toMap().keys.joinToString(\",\")" to m.toMap().keys.joinToString(","),
                "$mSrc.toMutableMap().keys.joinToString(\",\")" to m.toMutableMap().keys.joinToString(","),
            ),
            prelude =
                """
                fun forInDestructured(): String {
                    val parts = mutableListOf<String>()
                    for ((k, v) in $mSrc) { parts.add("${'$'}k=${'$'}v") }
                    return parts.joinToString(",")
                }

                fun forInEntries(): String {
                    val parts = mutableListOf<String>()
                    for (e in $mSrc) { parts.add(e.key) }
                    return parts.joinToString(",")
                }

                fun forEachOrder(): String {
                    val parts = mutableListOf<String>()
                    $mSrc.forEach { e -> parts.add(e.key) }
                    return parts.joinToString(",")
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `mutation appends, overwrites keep position, remove then re-put moves to the end`() {
        assertKotlinParity(
            listOf(
                "putsAppendInOrder()" to "z,y,x",
                "overwriteKeepsPosition()" to "b,a,c",
                "removeThenRePutMovesToTheEnd()" to "a,c,b",
                "putAllFollowsTheSourceOrder()" to "b,a,z,y",
                "clearThenRefillStartsOver()" to "q,p",
            ),
            prelude =
                """
                fun putsAppendInOrder(): String {
                    val t = mutableMapOf<String, Int>()
                    t["z"] = 1
                    t.put("y", 2)
                    t["x"] = 3
                    return t.keys.joinToString(",")
                }

                fun overwriteKeepsPosition(): String {
                    val t = mutableMapOf("b" to 1, "a" to 2, "c" to 3)
                    t["a"] = 9
                    return t.keys.joinToString(",")
                }

                fun removeThenRePutMovesToTheEnd(): String {
                    val t = mutableMapOf("b" to 1, "a" to 2, "c" to 3)
                    t.remove("b")
                    t["b"] = 9
                    return t.keys.joinToString(",")
                }

                fun putAllFollowsTheSourceOrder(): String {
                    val t = mutableMapOf("b" to 1, "a" to 2)
                    t.putAll(mapOf("z" to 8, "y" to 9))
                    return t.keys.joinToString(",")
                }

                fun clearThenRefillStartsOver(): String {
                    val t = mutableMapOf("b" to 1, "a" to 2)
                    t.clear()
                    t["q"] = 1
                    t["p"] = 2
                    return t.keys.joinToString(",")
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `map algebra and the list-to-map builders preserve order`() {
        assertKotlinParity(
            listOf(
                "($mSrc + (\"z\" to 9)).keys.joinToString(\",\")" to
                    (m + ("z" to 9)).keys.joinToString(","),
                "($mSrc + mapOf(\"z\" to 8, \"y\" to 9)).keys.joinToString(\",\")" to
                    (m + mapOf("z" to 8, "y" to 9)).keys.joinToString(","),
                "($mSrc - \"a\").keys.joinToString(\",\")" to (m - "a").keys.joinToString(","),
                "($mSrc - listOf(\"a\", \"c\")).keys.joinToString(\",\")" to
                    (m - listOf("a", "c")).keys.joinToString(","),
                """listOf("b", "a", "c").associateBy { it }.keys.joinToString(",")""" to
                    listOf("b", "a", "c").associateBy { it }.keys.joinToString(","),
                """listOf("b", "a", "c").associateWith { it.length }.keys.joinToString(",")""" to
                    listOf("b", "a", "c").associateWith { it.length }.keys.joinToString(","),
                """listOf("bb", "a", "cc", "d").groupBy { it.length }.keys.joinToString(",")""" to
                    listOf("bb", "a", "cc", "d").groupBy { it.length }.keys.joinToString(","),
                """listOf("b" to 1, "a" to 2, "c" to 3).toMap().keys.joinToString(",")""" to
                    listOf("b" to 1, "a" to 2, "c" to 3).toMap().keys.joinToString(","),
                "$mSrc.filterKeys { it != \"a\" }.keys.joinToString(\",\")" to
                    m.filterKeys { it != "a" }.keys.joinToString(","),
                "$mSrc.filterValues { it > 1 }.keys.joinToString(\",\")" to
                    m.filterValues { it > 1 }.keys.joinToString(","),
            ),
        )
    }

    /**
     * A GENERATED config map is hundreds of entries in one literal. As varargs that blew lua's
     * ~250-argument call ceiling ("function or expression too complex" under luaj, register
     * exhaustion on 5.1) — caught in a consumer's gate, pinned here: one entries TABLE has no
     * such ceiling, and order still holds across the whole width.
     */
    @Test
    fun `a four-hundred-entry map literal loads and keeps insertion order`() {
        val entries = (1..400).joinToString(", ") { "\"k${"$"}{it.toString().padStart(3, '0')}\" to $it" }
        val lua =
            transpile(
                """
                fun probe(): String {
                    val m = mapOf($entries)
                    return m.size.toString() + "/" + m.keys.first() + "/" + m.keys.last()
                }
                """,
            )
        val globals = org.luaj.vm2.lib.jse.JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "/ktox-lib.lua" }.readText()
        globals.load(lib, "ktox-lib.lua").call()
        globals.load(lua, "@Test.lua").call()
        assertEquals("400/k001/k400", globals.get("probe").call().tojstring())
    }
}
