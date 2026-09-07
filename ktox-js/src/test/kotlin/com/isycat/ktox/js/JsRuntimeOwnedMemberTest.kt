package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A call to a member of a class the RUNTIME provides — the JDK's behind a Kotlin alias (`HashMap`,
 * `ArrayList`, `StringBuilder`) or the standard library's (`MutableMap`, `MutableList`, `Random`) —
 * keeps the runtime's face whatever the member's overloads: it lowers to the JS the runtime
 * mapping always produced, never to a descriptor-suffixed name.
 *
 * `java.util.HashMap` declares `remove(Object)` beside `remove(Object, Object)`, so the frontend's
 * slot space calls `remove` contested, and `scripted.remove(unitName)` emitted
 * `this.scripted.remove_K(unitName)` — a TypeError on the `Map` the runtime's map is, silent at
 * transpile time (the live addon's QuestNpcs shape). Executed under node.
 */
class JsRuntimeOwnedMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-runtime-owned-member").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertRuns(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        // The runtime module a sequence-typed value needs in-engine, loaded the way the engine does.
        val sequenceLib =
            if ("KtoxSequence" in js) {
                checkNotNull(javaClass.getResourceAsStream("/ktox_sequence.js")) { "ktox_sequence.js missing" }
                    .bufferedReader()
                    .readText() + "\n"
            } else {
                ""
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + sequenceLib + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "runtime-owned-member.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ): String {
        val js = transpile(source)
        assertRuns(js, expected)
        return js
    }

    @Test
    fun `HashMap remove on a class field lowers to the runtime's delete`() {
        val js =
            assertProbe(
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
                "greet false -",
            )
        assertContains(js, ".delete(", message = "the JDK member keeps the runtime's lowering:\n$js")
        assertTrue(!js.contains("remove_K"), "no descriptor suffix on a JDK member:\n$js")
    }

    @Test
    fun `MutableMap remove and the MutableList faces keep their lowerings`() {
        assertProbe(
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
            "1 1 false | true a z,c,d",
        )
    }

    @Test
    fun `ArrayList add, add at index and remove lower to the array operations`() {
        val js =
            assertProbe(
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
                "true z,b 2",
            )
        assertContains(js, "l.splice(0, 0, \"z\")", message = "java.util.ArrayList.add(int, E) keeps the runtime's lowering:\n$js")
        assertTrue(!js.contains("add_Int"), "no descriptor suffix on a JDK member:\n$js")
    }

    @Test
    fun `String substring overloads keep the string lowering`() {
        assertProbe(
            """
            fun probe(): String {
                val s = "hello world"
                return s.substring(6) + "|" + s.substring(0, 5)
            }
            """,
            "world|hello",
        )
    }

    @Test
    fun `the stdlib Random object's overloaded nextInt keeps its lowering`() {
        val js =
            assertProbe(
                """
                import kotlin.random.Random

                fun probe(): String = "" + Random.nextInt(1, 2)
                """,
                "1",
            )
        assertTrue(!js.contains("nextInt_"), "a compiled stdlib class is the runtime's:\n$js")
    }

    /**
     * `StringBuilder` has no lowering in this target (`new StringBuilder()` is a ReferenceError), so
     * only the emitted face is asserted: `java.lang.StringBuilder.append` has a dozen overloads, and
     * every one of them keeps the runtime's name.
     */
    @Test
    fun `StringBuilder append overloads keep the runtime's name`() {
        val js =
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
        assertContains(js, "sb.append(\"x\")", message = js)
        assertContains(js, "sb.append(1)", message = js)
        assertTrue(!js.contains("append_"), "no descriptor suffix on a JDK member:\n$js")
    }

    /**
     * `step`, `until` and `downTo` are the stdlib's when the frontend binds them there — an explicit
     * import of the compiled `kotlin.ranges` declaration changes nothing — and a user's own
     * `infix fun … step` on his type claims its name.
     */
    @Test
    fun `range steps lower for the stdlib and stay calls for a user infix of the same name`() {
        val js =
            assertProbe(
                """
                import kotlin.ranges.downTo
                import kotlin.ranges.step
                import kotlin.ranges.until

                class Ruler(val marks: Int)

                infix fun Ruler.step(n: Int): String = "ruler:" + marks + "/" + n

                fun probe(): String {
                    val up = mutableListOf<Int>()
                    for (i in 0 until 9 step 3) up.add(i)
                    val down = mutableListOf<Int>()
                    for (i in 8 downTo 0 step 4) down.add(i)
                    val dotted = mutableListOf<Int>()
                    for (i in (1..7).step(2)) dotted.add(i)
                    return up.joinToString(",") + " " + down.joinToString(",") + " " + dotted.joinToString(",") + " " + (Ruler(5) step 2)
                }
                """,
                "0,3,6 8,4,0 1,3,5,7 ruler:5/2",
            )
        assertTrue(!js.contains("step(3)") && !js.contains("step(4)") && !js.contains("step(2)"), "the stdlib steps are loops, not calls:\n$js")
    }

    /**
     * A bare stdlib-named call is the stdlib's when the frontend binds it there — an explicit
     * `kotlin.math` import resolves to the compiled declaration and is no claim — and a user's own
     * top-level function or invokable member of the name is the callee.
     */
    @Test
    fun `an imported kotlin math function lowers bare and a user function of the name claims it`() {
        assertProbe(
            """
            import kotlin.math.abs
            import kotlin.math.min
            import kotlin.math.truncate

            fun max(a: Int, b: Int): String = "user-max:" + a + "/" + b

            class Ruler {
                val min: Int = 7

                fun clamp(): String = "" + min(3, 9) + "/" + min
            }

            fun probe(): String = "" + truncate(2.7).toInt() + " " + abs(-3) + " " + max(1, 2) + " " + Ruler().clamp()
            """,
            "2 3 user-max:1/2 3/7",
        )
    }

    /**
     * A receiver only the frontend types (it comes out of a function value) as a stdlib collection,
     * map, sequence — or the JDK's `HashMap` behind its alias — is the stdlib's whatever program
     * class shares the member's name, even a class NAMED `List` (the #200 shape: the by-name
     * resolver claims a `kotlin.collections.List` receiver for the namesake by simple name); a
     * receiver of the program's own class keeps its own member. The namesake class is declared to
     * claim, never called: `List().isEmpty()` is hijacked by the constructor-NAME check
     * `resolvesToCollectionType`, a gap of its own.
     */
    @Test
    fun `a stdlib-typed member read keeps the collection lowering beside a user member of the name`() {
        assertProbe(
            """
            class List {
                fun isEmpty(): String = "user-list-empty"
            }

            class Shelf {
                fun containsKey(k: String): String = "shelf-" + k

                fun map(f: (Int) -> Int): String = "shelf-map"

                fun remove(k: String): String = "shelf-remove-" + k
            }

            class Bag {
                val units: kotlin.collections.List<Int> = listOf(1, 2)

                val tags: Map<String, Int> = mapOf("a" to 1)

                val seq: Sequence<Int> = sequenceOf(3, 4)

                val counts: HashMap<String, Int> = HashMap()

                init {
                    counts["k"] = 5
                }
            }

            fun probe(): String {
                val make: () -> Bag = { Bag() }
                val bag = make()
                val shelf = Shelf()
                val empty = if (bag.units.isEmpty()) "empty" else "full"
                val has = if (bag.tags.containsKey("a")) "has" else "lacks"
                val doubled = bag.seq.map { it * 2 }.toList().joinToString(",")
                val removed = bag.counts.remove("k") ?: -1
                val again = bag.counts.remove("k") ?: -1
                return empty + " " + has + " " + doubled + " " + removed + " " + again + " " +
                    shelf.containsKey("k") + " " + shelf.map { it } + " " + shelf.remove("z")
            }
            """,
            "full has 6,8 5 -1 shelf-k shelf-map shelf-remove-z",
        ).also { js ->
            assertContains(js, "bag.units.length === 0", message = "the namesake class does not claim the stdlib receiver:\n$js")
        }
    }

    /**
     * Constructing a runtime-owned class — a stdlib `Pair`, the JDK's `HashMap` and `ArrayList`
     * behind their aliases — is ordinary construction; a classpath-only data class the program
     * carries no artifact for renders as the literal its keys spell. The consumer runs without
     * the library loaded at all, so a `new Row` would be a ReferenceError.
     */
    @Test
    fun `runtime-owned constructions construct normally and a classpath data class is a literal`() {
        val js =
            assertProbe(
                """
                import overloadlib.Row

                fun probe(): String {
                    val p = Pair(1, 2)
                    val m = HashMap<String, Int>()
                    m["k"] = 5
                    val l = ArrayList<Int>()
                    l.add(9)
                    val row = Row(1, "a")
                    return "" + p.first + p.second + " " + m["k"] + " " + l.size + " " + row.id + row.label
                }
                """,
                "12 5 1 1a",
            )
        assertTrue(!js.contains("new Row"), "the classpath data class is a literal:\n$js")
    }

    /**
     * `as?` to a runtime-owned classifier — a built-in, a stdlib class, a JDK class behind its
     * alias — is never the opaque pass-through warning; a classpath class the program carries no
     * artifact for is.
     */
    @Test
    fun `safe casts to runtime-owned types do not warn and an opaque classpath class does`() {
        val warnings = mutableListOf<String>()
        val previous = com.isycat.ktox.core.KtoxDiagnostics.consumer
        com.isycat.ktox.core.KtoxDiagnostics.consumer = { warnings.add(it) }
        val js =
            try {
                transpile(
                    """
                    import overloadlib.Choice

                    fun asString(x: Any?): String? = x as? String
                    fun asList(x: Any?): List<Int>? = x as? List<Int>
                    fun asMap(x: Any?): HashMap<String, Int>? = x as? HashMap<String, Int>
                    fun asPair(x: Any?): Pair<Int, Int>? = x as? Pair<Int, Int>
                    fun asChoice(x: Any?): Choice? = x as? Choice

                    fun probe(): String = (asString("s") ?: "-") + " " + (asString(1) ?: "-")
                    """,
                )
            } finally {
                com.isycat.ktox.core.KtoxDiagnostics.consumer = previous
            }
        assertRuns(js, "s -")
        assertTrue(warnings.any { "as? Choice" in it }, "the opaque classpath class warns: $warnings\n$js")
        assertTrue(warnings.none { "as? String" in it || "as? List" in it || "as? HashMap" in it || "as? Pair" in it }, "runtime-owned types never warn: $warnings")
    }

    /**
     * A call through a function VALUE with a receiver (`Ctx(5).fn()`), a user `operator fun invoke`
     * used as a call (`d(3)`) and a plain function-typed parameter (`fn(6)`) each route by the
     * frontend's descriptor: the built-in function type's invoke against the program's own. The
     * receiver lambda reads nothing off its receiver: this target renders a receiver lambda's own
     * `this` under a name it never binds, a defect of the lambda emitter and not of the routing
     * pinned here, which the emitted text shows.
     */
    @Test
    fun `a receiver function value and a user invoke operator route by the frontend`() {
        val js =
            assertProbe(
                """
                class Doubler {
                    operator fun invoke(x: Int): String = "twice:" + (x * 2)
                }

                class Ctx(val n: Int)

                class Host {
                    fun withReceiver(fn: Ctx.() -> String): String = Ctx(5).fn()

                    fun plain(fn: (Int) -> String): String = fn(6)
                }

                fun probe(): String {
                    val d = Doubler()
                    val h = Host()
                    return d(3) + " " + h.withReceiver { "recv" } + " " + h.plain { "arg:" + it } + " " + d.invoke(4)
                }
                """,
                "twice:6 recv arg:6 twice:8",
            )
        assertContains(js, "fn(new Ctx(5))", message = "the receiver function value is called with its receiver first:\n$js")
        assertContains(js, "d.invoke(3)", message = "the program's own invoke operator is a member call:\n$js")
    }

    /**
     * An explicit `.invoke(…)` on a function VALUE — a `(Int) -> String`, a `Function1`, a
     * `KFunction1` — is the value's call, by the callee's descriptor (the function class's own
     * `invoke`, whichever face inherits it); the program's `operator fun invoke` stays a member
     * call. Beside it, a delegate operator's `KProperty<*>` parameter — the compiler's own
     * classification of the declared type — arrives as the property's name.
     */
    @Test
    fun `an explicit invoke on a function value is the value's call and a delegate's KProperty is its name`() {
        val js =
            assertProbe(
                """
                import kotlin.reflect.KFunction1
                import kotlin.reflect.KProperty

                class Doubler {
                    operator fun invoke(x: Int): String = "twice:" + (x * 2)
                }

                class Named {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "named:" + property.name
                }

                class Holder {
                    val label: String by Named()
                }

                fun greet(n: Int): String = "hi:" + n

                fun probe(): String {
                    val plain: (Int) -> String = { "arg:" + it }
                    val typed: Function1<Int, String> = { "fn:" + it }
                    val ref: KFunction1<Int, String> = ::greet
                    val d = Doubler()
                    return plain.invoke(1) + " " + typed.invoke(2) + " " + ref.invoke(3) + " " + d.invoke(4) + " " + Holder().label
                }
                """,
                "arg:1 fn:2 hi:3 twice:8 named:label",
            )
        assertContains(js, "plain(1)", message = js)
        assertContains(js, "typed(2)", message = js)
        assertContains(js, "ref(3)", message = js)
        assertContains(js, "d.invoke(4)", message = js)
    }

    /**
     * A receiver function value called BARE inside an extension body — `fn()` on a `Ctx.() -> R`
     * inside `fun Ctx.dsl` — passes the extension's own receiver, Kotlin's implicit `this`, as the
     * value's receiver: the frontend binds the invoke's receiver there, and the lowering spells it.
     * It emitted `fn()` before, and the lambda read its receiver off undefined. The lambda binds
     * that receiver as its leading `self`, and reads `n` off it.
     */
    @Test
    fun `a receiver function value called bare in an extension body takes the extension's receiver`() {
        val js =
            assertProbe(
                """
                class Ctx(val n: Int)

                fun Ctx.dsl(fn: Ctx.() -> String): String = fn() + "/" + this.fn()

                class Host(val ctx: Ctx) {
                    fun through(fn: Ctx.() -> String): String = ctx.fn()

                    fun withReceiver(fn: Ctx.() -> String): String = Ctx(5).fn()
                }

                fun probe(): String = Ctx(5).dsl { "n:" + n } + " " + Host(Ctx(7)).through { "h:" + n } + " " + Host(Ctx(1)).withReceiver { "recv:" + n }
                """,
                "n:5/n:5 h:7 recv:5",
            )
        assertContains(js, "fn(self)", message = "the bare invoke passes the receiver:\n$js")
    }
}
