package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #225/#226/#227: emitted JS that parses clean and dies (or lies) at first
 * call, found by auditing a consumer's whole emitted corpus.
 *
 * The shared root: an emission that silently diverges from a KOTLIN CONTRACT. An enum entry's
 * runtime value is its wire string, so `.name`/`.wire`/`.ordinal` reads were undefined; `!!` was
 * dropped, so a guaranteed NPE became NaN in the engine; `error()` emitted a call to a global JS
 * does not have; and a non-invokable member named `round` vetoed the kotlin.math intrinsic,
 * emitting a bare `round(` that is neither `this.round` nor `Math.round`.
 */
class JsRuntimeContractTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-runtime-contract-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    // ── #225: enum property reads on string-lowered entries ────────────────────────────────

    private val prestigeEnum = """
        enum class Prestige(val wire: String) {
            DIAMOND("diamond"),
            STAR("star"),
            CROWN("crown"),
            ;

            companion object {
                fun of(tier: Int): Prestige? = values().getOrNull(tier - 1)
            }
        }
    """

    @Test
    fun `enum emits name, ordinal and ctor-property sidecars`() {
        val js = transpileSource(prestigeEnum)
        assertContains(js, "__ktox_name = { [Prestige.DIAMOND]: \"DIAMOND\"")
        assertContains(js, "__ktox_ordinal = { [Prestige.DIAMOND]: 0")
        assertContains(js, "__ktox_prop_wire = { [Prestige.DIAMOND]: \"diamond\"")
    }

    @Test
    fun `enum name read routes through the sidecar, on the plain and the safe call alike`() {
        val js = transpileSource(
            prestigeEnum + """

            fun label(tier: Int): String = Prestige.of(tier)?.name ?: ""
            fun hard(p: Prestige): String = p.name
            """,
        )
        assertContains(js, "Prestige.__ktox_name[", message = "the read must be a sidecar lookup:\n$js")
        // The safe-call renderer used to re-emit the raw member when the lowering was not
        // receiver.x-shaped, silently undoing it on exactly the expression that found this bug.
        assertFalse(Regex("""\.name\b""").containsMatchIn(js), "a raw .name survives:\n$js")
    }

    @Test
    fun `fromWire finds by ctor property through the sidecar`() {
        val js = transpileSource(
            prestigeEnum + """

            fun fromWire(wire: String): Prestige? = Prestige.values().firstOrNull { it.wire == wire }
            """,
        )
        assertContains(js, "Prestige.__ktox_prop_wire[it]", message = "it.wire must be a sidecar lookup:\n$js")
    }

    // ── #226: `!!` must keep Kotlin's throw-on-null contract ───────────────────────────────

    @Test
    fun `non-null assertion throws instead of vanishing`() {
        val js = transpileSource(
            """
            fun pick(m: Map<String, Float>, k: String): Float = m[k]!!
            """,
        )
        assertContains(
            js,
            "ktox_exception(\"NullPointerException\"",
            message = "!! must emit a throwing check, of the type Kotlin throws:\n$js",
        )
    }

    // ── #225 second half: error() / TODO() throw in Kotlin, and JS has no such global ─────

    @Test
    fun `error and TODO lower to real throws`() {
        val js = transpileSource(
            """
            fun boom(reason: String): Nothing = error("dead: " + reason)

            fun later(): Int = TODO()
            """,
        )
        // `error(msg)` is an IllegalStateException in Kotlin, and says so: the clause written around it
        // (`catch (e: IllegalStateException)`) has to take it. `TODO()` is a NotImplementedError, with Kotlin's message.
        // Core lowers both to the throws they are.
        assertContains(js, "throw ktox_exception(\"IllegalStateException\", \"dead: \" + reason")
        assertContains(js, "throw ktox_exception(\"NotImplementedError\", \"An operation is not implemented.\"")
        assertFalse(Regex("""(?<![.\w])error\(""").containsMatchIn(js), "a bare error( call survives:\n$js")
    }

    // ── #227: a non-invokable member must not veto a kotlin.math intrinsic ─────────────────

    @Test
    fun `a member property named round does not defeat the math intrinsic`() {
        val js = transpileSource(
            """
            import kotlin.math.round

            class Panelish {
                private var round: Int = -1

                fun place(x: Float): Float {
                    round = 2
                    return round(x)
                }
            }
            """,
        )
        // kotlin.math.round is half to even, which Math.round is not: the intrinsic is the runtime's ktox_round.
        assertContains(js, "ktox_round(", message = "the call must reach the intrinsic:\n$js")
        assertFalse(Regex("""(?<![.\w])round\(""").containsMatchIn(js), "a bare round( call survives:\n$js")
        // And the PROPERTY keeps being a property — the write must stay on the instance.
        assertTrue(js.contains("this.round = 2"), "the member write must remain member-qualified:\n$js")
    }

    @Test
    fun `a ctor arg referencing another enum's entry is folded to its literal`() {
        val js = transpileSource(
            """
            enum class Type {
                ELECTRIC, GRASS
            }

            enum class Terrain(val boosted: Type) {
                ELECTRIC(Type.ELECTRIC),
                GRASSY(Type.GRASS),
            }
            """,
        )
        // Panorama has no module system: a sidecar referencing Type at LOAD time is a
        // ReferenceError whenever Type's file loads later. An enum entry is a constant.
        assertContains(js, "__ktox_prop_boosted = { [Terrain.ELECTRIC]: \"ELECTRIC\", [Terrain.GRASSY]: \"GRASS\" }")
    }
}
