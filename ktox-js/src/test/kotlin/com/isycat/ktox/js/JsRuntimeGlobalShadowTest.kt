package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Kotlin local named like a JavaScript built-in the emitted code reads, EXECUTED on V8.
 *
 * `Math`, `Map`, `Set`, `Object`, `Number`, `String`, `parseInt` and friends are ordinary Kotlin names, so a program
 * may name a local after any of them - and emitted code reads them as FREE names in the user's own scope: an Int
 * division becomes `Math.trunc(a / b)`, `setOf` becomes `new Set(…)`, `toInt()` becomes `parseInt(…)`. The local
 * shadowed the built-in the emitted line was calling.
 *
 * Core renames such a local for every target ([com.isycat.ktox.core.KotlinMetadata.RESERVED_LOCAL_NAMES]); which
 * names those are is held to what the emitters write by TargetRuntimeGlobalsAreReservedTest.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class JsRuntimeGlobalShadowTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-global-shadow").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output} // $js"
    }

    private fun shadowed(): String {
        val Math = 2
        val Set = 3
        val Map = 4
        val Number = 5
        val half = 7 / Math
        val unique = setOf("a", "b", "a")
        val byKey = mapOf("k" to Map)
        return "$half,${unique.size},${byKey["k"]},$Set,$Number"
    }

    private fun parsedThrough(parseInt: Int): String {
        val Object = "9"
        val String = "x"
        val parsed = Object.toInt() + parseInt
        return "$parsed,$String"
    }

    private enum class Kind { FIRST, SECOND }

    private data class Node(
        val Map: Kind,
        val Number: Int,
    ) {
        fun describe(): String = "$Map/$Number"
    }

    @Test
    fun `a property named like a JavaScript built-in keeps its name`() {
        // A MEMBER is reached through its owner, so it never shadows anything and never renames. The rename's
        // fallback for nodes the frontend never analyzed counted a constructor `val` as a local, so a read it did
        // not analyze renamed while the property did not. An ENUM property is how that happens in practice: the
        // enum string form is rewritten into a `__ktox_name` read long after the file was analyzed, and pocket2's
        // UGraphNode.toString went out reading an undefined name (caught in its staged output, not by a test).
        assertEquals(
            Node(Kind.FIRST, 1).describe() + ";" + Node(Kind.SECOND, 2),
            runProbe(
                """
                enum class Kind { FIRST, SECOND }

                data class Node(val Map: Kind, val Number: Int) {
                    fun describe(): String = "${'$'}Map/${'$'}Number"
                }

                fun probe(): String = Node(Kind.FIRST, 1).describe() + ";" + Node(Kind.SECOND, 2)
                """,
            ),
        )
    }

    private fun besideTheTypesOfTheSameName(): String {
        val Map = 4
        val String = "s"
        val byKey: Map<String, Int> = mapOf("a" to Map)
        return "${byKey["a"]},$String"
    }

    @Test
    fun `a local named Map does not rename the type Map`() {
        // Kotlin keeps types and values in different namespaces, so `Map<String, Int>` still names the type with a
        // local `Map` in scope. The rename follows what each reference RESOLVES to; a rename by spelling alone would
        // have written a type named after the local.
        assertEquals(
            besideTheTypesOfTheSameName(),
            runProbe(
                """
                fun besideTheTypesOfTheSameName(): String {
                    val Map = 4
                    val String = "s"
                    val byKey: Map<String, Int> = mapOf("a" to Map)
                    return "${'$'}{byKey["a"]},${'$'}String"
                }

                fun probe(): String = besideTheTypesOfTheSameName()
                """,
            ),
        )
    }

    @Test
    fun `locals named like the JavaScript built-ins the emitted code reads`() {
        assertEquals(
            shadowed(),
            runProbe(
                """
                fun shadowed(): String {
                    val Math = 2
                    val Set = 3
                    val Map = 4
                    val Number = 5
                    val half = 7 / Math
                    val unique = setOf("a", "b", "a")
                    val byKey = mapOf("k" to Map)
                    return "${'$'}half,${'$'}{unique.size},${'$'}{byKey["k"]},${'$'}Set,${'$'}Number"
                }

                fun probe(): String = shadowed()
                """,
            ),
        )
    }

    @Test
    fun `a parameter named parseInt next to a string conversion`() {
        assertEquals(
            parsedThrough(4),
            runProbe(
                """
                fun parsedThrough(parseInt: Int): String {
                    val Object = "9"
                    val String = "x"
                    val parsed = Object.toInt() + parseInt
                    return "${'$'}parsed,${'$'}String"
                }

                fun probe(): String = parsedThrough(4)
                """,
            ),
        )
    }
}
