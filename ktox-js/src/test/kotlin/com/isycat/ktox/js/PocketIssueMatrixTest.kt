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
 * Verification matrix for the pocket2 KTOX-ISSUES list (JS side): one test per issue whose
 * fix status needed CONFIRMING before the consumer workaround is unwound.
 */
class PocketIssueMatrixTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-issue-matrix").toFile()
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

    @Test
    fun `kotlin random maps to Math_random in js (import-gated, single-eval args)`() {
        // Parity with ktox-lua's ktox_random: ONE shared source (pocket2's IdGenerator)
        // must transpile to both targets from kotlin.random.Random.
        val js = transpileSource(
            """
            import kotlin.random.Random

            fun roll(sides: Int): Int {
                return Random.nextInt(sides)
            }

            fun rollBetween(from: Int, until: Int): Int {
                return Random.nextInt(from, until)
            }

            fun coin(): Boolean {
                return Random.nextBoolean()
            }
            """,
        )
        assertContains(js, "Math.floor(Math.random() * (sides))", message = "one-arg nextInt: $js")
        assertContains(js, "(Math.random() < 0.5)", message = "nextBoolean: $js")
        // Two-arg form binds its arguments once (a side-effecting arg must not re-roll).
        assertContains(js, "((from, until) => from + Math.floor(Math.random() * (until - from)))(from, until)", message = "two-arg nextInt: $js")
        assertFalse(js.contains("Random.nextInt"), "Random receiver must not survive: $js")
    }

    @Test
    fun `issue 24 - deferred val declaration emits let, not const`() {
        val js = transpileSource(
            """
            fun f(flag: Boolean): Int {
                val x: Int
                if (flag) {
                    x = 1
                } else {
                    x = 2
                }
                return x
            }
            """,
        )
        assertFalse(js.contains("const x;"), "#24: deferred val emitted `const x;` (TDZ/assign error):\n$js")
    }

    @Test
    fun `issue 24 - float literal suffix does not leak into JS defaults`() {
        val js = transpileSource(
            """
            fun schedule(delay: Float = 0.03f) {
            }
            """,
        )
        assertFalse(js.contains("0.03f"), "#24: Float suffix leaked into JS:\n$js")
    }

    @Test
    fun `issue 25 - mapOf literal with to-pairs emits valid JS`() {
        val js = transpileSource(
            """
            val NAMES: Map<String, String> = mapOf("a" to "b", "c" to "d")
            """,
        )
        assertFalse(js.contains(" to "), "#25: infix `to` survived into JS:\n$js")
        assertContains(js, "new Map(", message = "#25: no Map construction emitted:\n$js")
    }

    @Test
    fun `issue 27 - externalSource val with NativeName emits nothing`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource

            interface JsObjectApi {
                @NativeName("values")
                fun <T> jsValues(obj: Any?): List<T>
            }

            @NativeName("Object")
            val JsObject: JsObjectApi = externalSource()

            fun f(o: Any?): List<Int> = JsObject.jsValues(o)
            """,
        )
        assertFalse(js.contains("externalSource"), "#27: externalSource initializer emitted:\n$js")
        assertFalse(
            Regex("""const Object\b""").containsMatchIn(js),
            "#27: emitted const shadows the JS builtin `Object`:\n$js",
        )
        assertContains(js, "Object.values(", message = "#27: call site did not rename to the JS builtin:\n$js")
    }

    @Test
    fun `issue 48 - custom getters are METHODS and every read is a call`() {
        // The deployment target is a bare V8 host: accessors emit as getX()/setX() METHODS
        // and core rewrites EVERY read site — typed, implicit-this, and lambda-param receivers
        // alike — to the call form. No ES6 `get x()` syntax, no plain reads of accessor names.
        val js = transpileSource(
            """
            class Frame(private val id: Int) {
                val heroId get() = id * 2

                fun describe(): Int = heroId + 1
            }

            class Registry {
                val frames = mutableListOf<Frame>()

                fun sum(): Int {
                    var total = 0
                    frames.forEach { u -> total += u.heroId }
                    return total
                }
            }
            """,
        )
        assertContains(js, "getHeroId()", message = "#48: declaration must be a getX() METHOD:\n" + js)
        assertContains(js, "this.getHeroId() + 1", message = "#48: in-class read must call the accessor:\n" + js)
        assertContains(js, "u.getHeroId()", message = "#48: lambda-param receiver read must call the accessor:\n" + js)
        assertFalse(js.contains("get heroId()"), "#48: no ES6 accessor syntax may remain:\n" + js)
    }

    @Test
    fun `issue 65 - string-backed enum entries carry their constructor value`() {
        // Wire parity with the lua target: a string-backed enum's runtime value is its FIRST
        // constructor argument (else @NativeName, else the entry name). JS previously always
        // emitted the entry NAME, so a value crossing the server/client wire compared unequal.
        val js = transpileSource(
            """
            enum class Sellability(val id: String) {
                NOT_OWNED("notOwned"),
                VALID("valid"),
            }

            enum class GameState {
                PREP,
                BATTLE,
            }
            """,
        )
        assertContains(js, "NOT_OWNED: \"notOwned\"", message = "#65: ctor value must be the runtime value:\n$js")
        assertContains(js, "VALID: \"valid\"", message = "#65: ctor value must be the runtime value:\n$js")
        assertContains(js, "PREP: \"PREP\"", message = "#65: bare entries keep their name:\n$js")
    }

    @Test
    fun `issue 70 - inherited source-base member reads qualify with this`() {
        // Mirror of the lua #70: a property inherited from a SOURCE base class read from a
        // subclass method must emit `this.<name>` — a bare name is a ReferenceError (or a
        // silently-shadowing global) in emitted JS.
        val js = transpileSource(
            """
            abstract class Base(
                val condition: String,
            ) {
                protected var registration: Any? = null
            }

            class Child : Base("slp") {
                fun probe(): String {
                    if (registration != null) {
                        return condition
                    }
                    return condition
                }
            }
            """,
        )
        assertContains(js, "this.registration", message = "#70: inherited body var must read via this:\n$js")
        assertContains(js, "return this.condition", message = "#70: inherited ctor-param val must read via this:\n$js")
    }

    @Test
    fun `issue 66 - Map indexing emits the Map API, not property brackets`() {
        // Kotlin `m[k]` / `m[k] = v` on a Map lower to get/set. The JS runtime container is a
        // real `Map`, where brackets are PROPERTY access: reads come back undefined and writes
        // silently lose the entry.
        val js = transpileSource(
            """
            fun f(m: MutableMap<String, Int>): Int? {
                m["a"] = 1
                return m["a"]
            }
            """,
        )
        assertContains(js, ".set(\"a\", 1)", message = "#66: indexed store must emit Map.set:\n$js")
        assertContains(js, ".get(\"a\")", message = "#66: indexed read must emit Map.get:\n$js")
        assertFalse(js.contains("m[\"a\"]"), "#66: bracket access on a JS Map is a property access:\n$js")
    }

    @Test
    fun `issue 50 - expression run block emits an IIFE, not a bare run call`() {
        val js = transpileSource(
            """
            fun f(): Int {
                val x = run {
                    val a = 1
                    a + 1
                }
                return x
            }
            """,
        )
        assertFalse(Regex("""\brun\(""").containsMatchIn(js), "#50: bare `run(` global call emitted:\n$js")
    }

    @Test
    fun `issue 51 - equality with null matches undefined too`() {
        val js = transpileSource(
            """
            fun f(v: Any?): Boolean = v == null
            """,
        )
        assertFalse(
            js.contains("v === null"),
            "#51: strict `=== null` lets `undefined` through every null-guard:\n$js",
        )
        assertContains(js, "== null", message = "#51: no null comparison emitted at all:\n$js")
    }

    @Test
    fun `issue 51 - if-guard on nullable value matches undefined too`() {
        val js = transpileSource(
            """
            fun f(v: Any?): Int {
                if (v != null) {
                    return 1
                }
                return 0
            }
            """,
        )
        assertFalse(
            js.contains("v !== null"),
            "#51: strict `!== null` guard passes `undefined` through:\n$js",
        )
    }

    @Test
    fun `issue 44 - Map keys and values reads emit callable forms on real JS Maps`() {
        val js = transpileSource(
            """
            fun f(m: MutableMap<String, Int>): List<String> {
                val out = mutableListOf<String>()
                m.keys.forEach { k -> out.add(k) }
                return out
            }
            """,
        )
        assertFalse(
            Regex("""m\.keys[^(]""").containsMatchIn(js),
            "#44: Map.keys emitted as a raw property read (a function on a JS Map):\n$js",
        )
    }

    @Test
    fun `issue 9 - JS overloads do not silently collide`() {
        val js = try {
            transpileSource(
                """
                object Listeners {
                    fun listen(cb: () -> Unit) {
                    }

                    fun listen(name: String, cb: () -> Unit) {
                    }
                }
                """,
            )
        } catch (e: Exception) {
            return // loud rejection is an acceptable fix
        }
        val defs = Regex("""listen\s*\(""").findAll(js.substringAfter("class").substringBefore("new ")).count()
        assertTrue(defs != 2 || js.contains("listen_"), "#9: colliding overload definitions:\n$js")
    }
    @Test
    fun `issue 49 - source wire-class property on an unattributable receiver stays a plain field`() {
        val js = transpileSource(
            """
            data class PlayerScore(var wins: Int, var streak: Int)

            class Board(val score: PlayerScore) {
                fun bump() {
                    score.streak += 1
                }
            }

            fun f(anything: Any?): Int {
                @Suppress("UNCHECKED_CAST")
                val p = anything as Board
                p.score.streak += 1
                return p.score.streak
            }
            """.trimIndent(),
        )
        assertFalse(
            js.contains("GetStreak"),
            "#49: plain source property converted to an engine accessor:\n$js",
        )
    }
    @Test
    fun `issue 49 - comparator lambda params do not borrow an unrelated source custom getter`() {
        val js = transpileSource(
            """
            class PlayerFrame {
                val order: Float get() = 1f
            }

            class Node(val tier: Int, val order: Int)

            fun <T> toArray(networked: Any?): List<T> = listOf()

            fun f(o: Any?): List<Node> =
                toArray<Node>(o).sortedWith { a, b ->
                    if (a.tier == b.tier) a.order - b.order else a.tier - b.tier
                }
            """.trimIndent(),
        )
        assertFalse(
            js.contains("a.getOrder()"),
            "#49: comparator param read borrowed an unrelated class's custom getter: " + js,
        )
    }

    @Test
    fun `issue 114 - OrNull collection terminals lower to JS instead of passing through verbatim`() {
        // firstOrNull() on a JS array emitted `arr.firstOrNull()` — a TypeError at runtime
        // (pocket2 inventory geometry probe). The whole OrNull family must lower.
        val js = transpileSource(
            """
            fun f(items: List<Int>): Int? = items.firstOrNull()

            fun g(items: List<Int>): Int? = items.firstOrNull { it > 1 }

            fun h(items: List<Int>): Int? = items.lastOrNull()

            fun i(items: List<Int>): Int? = items.lastOrNull { it > 1 }

            fun j(items: List<Int>, idx: Int): Int? = items.getOrNull(idx)
            """.trimIndent(),
        )
        assertFalse(
            js.contains(".firstOrNull") || js.contains(".lastOrNull") || js.contains(".getOrNull"),
            "#114: an OrNull terminal passed through verbatim (runtime TypeError): " + js,
        )
        assertContains(js, "__a.length > 0 ? __a[0] : null", false, "#114 firstOrNull(): " + js)
        assertContains(js, ".find(", false, "#114 firstOrNull(predicate) should use Array.find: " + js)
        assertContains(js, "__a[__a.length - 1]", false, "#114 lastOrNull(): " + js)
        assertContains(js, ".findLast(", false, "#114 lastOrNull(predicate) should use findLast: " + js)
        assertContains(js, "__i >= 0 && __i < __a.length", false, "#114 getOrNull(): " + js)
    }
}
