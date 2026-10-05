package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import com.isycat.ktox.core.KtoxUnsupportedException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    /** Transpiles [target] with every entry of [files] in the module (order-independent). */
    private fun transpileMany(
        files: List<Pair<String, String>>,
        target: String,
    ): String {
        val written = files.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return transpiler.transpile(written.first { it.name == target }, allSourceFiles = written)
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
        // Two-arg form binds its arguments once (a side-effecting arg must not re-roll). The PARAMETER named `until`
        // is `until_` in every target: lua reserves the word, and core renames such a local for all of them at once.
        assertContains(js, "((from, until) => from + Math.floor(Math.random() * (until - from)))(from, until_)", message = "two-arg nextInt: $js")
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

    @Test
    fun `issue 182 - a bare call on the implicit this renames its inherited extern member`() {
        // Kotlin's THIRD implicit-receiver shape, after the scope-lambda receiver (#139) and the
        // extension receiver (#166): a bare call inside a class that INHERITS the member from a
        // classpath extern. It has no receiver expression to type, so #180's deletion of the
        // by-name import scan left it with no rename route at all and 22 pocket2 panorama sites
        // shipped `this.setHasClass(...)` for an engine `SetHasClass` — panels failed to load.
        val js = transpileSource(
            """
            import js.ExternPanel

            class PopupLayerView : ExternPanel() {
                fun onLoad() {
                    setDisableFocusOnMouseDown(true)
                    addClass("Active")
                    setHasClass("Expanded", hasClass("Active"))
                }

                fun reset() {
                    sizeToChildren()
                    onLoad()
                }
            }
            """.trimIndent(),
        )
        assertContains(js, "this.SetDisableFocusOnMouseDown(true)", false, "#182: " + js)
        assertContains(js, """this.AddClass("Active")""", false, "#182: " + js)
        assertContains(js, """this.SetHasClass("Expanded", this.BHasClass("Active"))""", false, "#182: " + js)
        assertFalse(
            js.contains("setDisableFocusOnMouseDown") || js.contains("setHasClass") ||
                js.contains("addClass") || js.contains("hasClass"),
            "#182: an inherited extern member shipped its SOURCE name (nil at runtime): " + js,
        )
        // Negatives, in the same emission: an UNANNOTATED extern member and the class's OWN member
        // keep their source names — the rule renames only what the extern actually renames.
        assertContains(js, "this.sizeToChildren()", false, "#182: unannotated extern member: " + js)
        assertContains(js, "this.onLoad()", false, "#182: the class's own member: " + js)
    }

    @Test
    fun `issue 182 - a same-named top-level function of another arity keeps the bare call`() {
        // The arity gate: the extern declares addClass(String), so a two-argument top-level
        // `addClass` is a DIFFERENT function and Kotlin binds it, not the inherited member.
        val js = transpileSource(
            """
            import js.ExternPanel

            fun addClass(name: String, times: Int): String = name.repeat(times)

            class Tagged : ExternPanel() {
                fun tag(): String = addClass("x", 2)
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("AddClass"), "#182: an unrelated same-named function was renamed: " + js)
    }

    @Test
    fun `issue 184 - an extension function keeps its free face through a safe call`() {
        // The JS twin of the lua temp-chain hole. ALL extension functions route to the free face
        // `Receiver_N_ext_name(recv, args)`, and that routing lived in transpileDotFallback —
        // but transpileSafeDotFallback delegated to transpileDotCall, one level BELOW it, whose
        // tail is plain `receiver.name(args)`. So `panel?.someExtension()` emitted a TypeError
        // while the identical direct call emitted the free call. The #140 comment on that line
        // claimed "ONE selector-rendering path"; it pointed at the wrong level.
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("CPanel")
            interface Wire {
                @NativeName("GetId")
                fun wireId(): String
            }

            class Tag(val id: String)

            fun Wire.findTag(id: String): Tag? = Tag(id)

            class View {
                fun directFn(p: Wire): Tag? = p.findTag("a")

                fun safeFn(p: Wire?): Tag? = p?.findTag("b")

                fun chain(s: Wire?): String? = s?.findTag("c")?.id
            }
            """,
        )
        assertContains(js, """Wire_N_ext_findTag(p, "a")""", false, "#184 direct call routes free: " + js)
        assertContains(
            js,
            """(p != null ? Wire_N_ext_findTag(p, "b") : null)""",
            false,
            "#184 a safe call routes free too: " + js,
        )
        assertContains(js, """Wire_N_ext_findTag(s, "c")""", false, "#184 multi-step safe chain: " + js)
        assertFalse(js.contains(".findTag("), "#184: never method dispatch on an extension: " + js)
    }

    @Test
    fun `issue 184 - a plain member call through a safe call still renames and dispatches as a member`() {
        // The narrowness negative: only EXTENSION callees take the free face. An inherited extern
        // member keeps method dispatch under its rename, through `?.` exactly as directly.
        val js = transpileSource(
            """
            import js.ExternPanel

            fun show(p: ExternPanel?): Boolean? = p?.hasClass("Active")
            """,
        )
        assertContains(js, """p.BHasClass("Active")""", false, "#184: members keep member dispatch: " + js)
        assertFalse(js.contains("_N_ext_hasClass"), "#184: a member is not an extension: " + js)
    }

    @Test
    fun `issue 187 - a bare call to a SAME-PACKAGE extern renames like an imported one`() {
        // The JS twin, pinned because #182's lesson was that a lua-only pin misses a whole side.
        // The decision is core's: overload selection compared a FUNCTION-TYPED parameter by simple
        // name, found no match, and dropped the resolved callee — @NativeName and all — so a bare
        // call passing a lambda emitted its SOURCE name as a nil global.
        val js =
            transpileMany(
                listOf(
                    "Runtime.kt" to
                        """
                        package app.lib

                        import com.isycat.ktox.annotations.NativeName

                        @NativeName("host_run")
                        fun hostRun(cb: () -> Any?): Any? = TODO()
                        """,
                    "Pump.kt" to
                        """
                        package app.lib

                        object Pump {
                            fun tick(cb: () -> Any?): Any? = hostRun(cb)
                        }
                        """,
                ),
                target = "Pump.kt",
            )
        assertContains(js, "host_run(cb)", false, "#187: same-package extern renames: " + js)
        assertFalse(js.contains("hostRun("), "#187: never the source name: " + js)
    }

    @Test
    fun `issue 189 - a bare implicit-this property READ inside an extension binds the receiver`() {
        // The JS twin. The decision is core's — a bare implicit-this PROPERTY read inside an
        // extension body was never qualified to the receiver (only the CALL half was, since
        // #166), so it emitted a receiverless global: undefined here, nil in lua, and in both
        // cases indistinguishable from a legitimate global read.
        val js =
            transpileSource(
                """
                class Bus(val ready: Boolean)

                class Ent(val hp: Int)

                val Ent.bus: Bus? get() = if (hp > 0) Bus(true) else null

                val Ent.armed: Boolean
                    get() {
                        val b = bus ?: return false
                        return b.ready
                    }

                fun explicit(e: Ent): Boolean = e.bus != null
                """,
            )
        // Whatever shape the emitter gives an extension-property read, the BARE one must be the
        // SAME shape as the explicit one with the enclosing extension's receiver parameter in the
        // receiver slot. That equivalence is the whole contract; the bug was that the bare form was
        // a receiverless global instead. Derived by substituting the receiver TOKEN rather than by
        // splicing a prefix, so the shape itself is free to change — and it did, from a member read
        // to the free getter call every extension property now emits (#247).
        val explicitForm = Regex("""return (\S+) != null;""").find(js)?.groupValues?.get(1)
        assertTrue(explicitForm != null, "#189: the explicit-receiver read did not emit: " + js)
        val bareForm = Regex("""\be\b""").replace(explicitForm!!, "self")
        assertTrue(bareForm != explicitForm, "#189: the explicit read named no receiver: " + js)
        assertContains(js, "const b = $bareForm;", false, "#189: the bare read binds the receiver: " + js)
        assertFalse(js.contains("const b = bus"), "#189: never a receiverless global read: " + js)
    }

    @Test
    fun `issue 192 - a MULTI-STATEMENT if-expression branch keeps its implicit return`() {
        // The lua half of this shipped invalid output: a truthy THEN branch licensed the compact
        // ternary on its own, so a multi-statement ELSE was spliced in as a block whose tail had
        // no return. JS has a real ternary and no such splice, so this pins that the branch
        // becomes a value-producing form here rather than asserting a specific one.
        val js =
            transpileSource(
                """
                fun describe(x: String): String = x + "!"

                fun label(x: String?): String {
                    val s = if (x == null) "<none>" else {
                        val t = describe(x)
                        "${'$'}x: ${'$'}t"
                    }
                    return s
                }
                """,
            )
        assertContains(js, "describe(x)", false, "#192: the leading statement survives: " + js)
        assertContains(js, "return", false, "#192: the branch returns its tail: " + js)
        assertFalse(js.contains("const s = (x == null ? \"<none>\" : {"), "#192: no object-literal splice: " + js)
    }

    @Test
    fun `issue 195 - an enum companion constant is assigned after the object, never as a static`() {
        // `static X = …` is class-body syntax; inside the object literal an enum emits it was a
        // SyntaxError that took the whole shared bundle down. And the initializer reads the enum,
        // so it cannot live inside the literal either — that is the const's temporal dead zone.
        val js =
            transpileSource(
                """
                enum class Prestige(val wire: String) {
                    DIAMOND("diamond"),
                    STAR("star"),
                    CROWN("crown"),
                    ;
                    companion object {
                        val MAX: Int = values().size
                    }
                }
                """,
            )
        assertFalse(js.contains("static MAX"), "#195: never a class-body static in an object literal: " + js)
        assertContains(js, "Prestige.MAX = ", false, "#195: the constant must be assigned: " + js)
        assertTrue(
            js.indexOf("};") < js.indexOf("Prestige.MAX = "),
            "#195: assigned AFTER the object binds, out of the const's dead zone: " + js,
        )
        assertTrue(
            js.indexOf("Prestige.MAX = ") < js.indexOf("Object.freeze(Prestige)"),
            "#195: statics land before the freeze, or the assignment is a silent no-op: " + js,
        )
    }

    @Test
    fun `issue 198 - minOfOrNull lowers instead of emitting a nonexistent Array method`() {
        // It was in core's collection-function list with no JS branch, so it fell through to a
        // plain method call: clean JS, and a TypeError the first time the shop drew a card.
        val js =
            transpileForNode(
                """
                class Unit(val prestige: Int)

                fun lowest(units: List<Unit>): Int = units.minOfOrNull { it.prestige } ?: 0
                """,
            )
        assertFalse(js.contains(".minOfOrNull("), "#198: never a bare Array method: " + js)
        // Executed: the least of the mapped values, and Kotlin's null for an empty list.
        runNode(
            js,
            """
            assert.strictEqual(lowest([new Unit(3), new Unit(1), new Unit(2)]), 1, "#198: the least prestige");
            assert.strictEqual(lowest([]), 0, "#198: an empty list answers null, and the elvis its default");
            """,
        )
    }

    @Test
    fun `issue 198 - a collection function neither Array nor KtoxSequence carries is answered in Kotlin`() {
        // `groupByTo` is in core's list, has no JS branch, and is on neither prototype - exactly the shape that
        // shipped, and the shape the guard then refused. It is Kotlin's own function, written in Kotlin now and
        // declared in the file that calls it, so nothing is emitted that the runtime would have to carry.
        val js =
            transpileSource(
                """
                fun groups(xs: List<Int>): Map<Boolean, MutableList<Int>> = xs.groupByTo(mutableMapOf()) { it > 1 }
                """,
            )
        assertContains(js, "function Iterable_N_ext_groupByTo(self, destination, keySelector)", false, "#198: " + js)
        assertFalse(js.contains(".groupByTo("), "#198: no call of a method no value has: " + js)
    }

    @Test
    fun `issue 198 - a sequence function is the runtime library's`() {
        // The other half of the gate: a sequence chain must not be refused. Its functions are the runtime library's,
        // written in Kotlin, and called as a library's are.
        val js =
            transpileSource(
                """
                fun firstTwo(xs: List<Int>): List<Int> = xs.asSequence().take(2).toList()
                """,
            )
        assertContains(js, "Sequence_N_ext_take(", false, "#198: a sequence op is the library's: " + js)
    }

    @Test
    fun `issue 209 - enum entries is the enum's values(), bare and qualified`() {
        // `entries` resolves to a SYNTHETIC member, so the name machinery had no declaration to
        // find and both faces leaked out verbatim — silent until the function first ran. The fix
        // is core's, so both language faces inherit it.
        val js =
            transpileSource(
                """
                enum class ItemRequirement(val wire: String) {
                    ANY("any"), NONE("none") ;

                    companion object {
                        fun fromWire(wire: String): ItemRequirement =
                            entries.find { it.wire == wire } ?: error("unknown " + wire)
                    }
                }

                fun wires(): List<String> = ItemRequirement.entries.map { it.wire }
                """,
            )
        assertFalse(
            Regex("[^.\\w]entries[^\\w]").containsMatchIn(js),
            "#209: no `entries` reference may survive: " + js,
        )
        assertContains(js, "ItemRequirement.values()", false, "#209: it reads the values table: " + js)
    }

    @Test
    fun `issue 209 - a MAP's entries is untouched`() {
        // Only a receiver NAMING a source enum may be rerouted — `entries` is a real property on
        // every Map in the language.
        val js =
            transpileSource(
                """
                enum class Wire { A, B }

                fun labels(m: Map<String, Int>): List<String> = m.entries.map { it.key }
                """,
            )
        val body = js.substringAfter("function labels(m)").substringBefore("\n}")
        assertFalse(body.contains("Wire"), "#209: no enum may be dragged in: " + js)
    }

    @Test
    fun `issue 210 - a named argument binds against the overload the call RESOLVES to`() {
        // Callee-by-NAME cannot choose between overloads. Bound against the wrong one, a named
        // argument matches no parameter of that name, falls back to POSITIONAL and lands in slot 0
        // -- the modifier's NAME written over the caster. Overload resolution is the compiler's job.
        val js =
            transpileSource(
                """
                fun Engine.apply(caster: String?, ability: String?, modifier: Int, table: Any?) {}

                class Engine {
                    fun apply(caster: String? = null, ability: String? = null, name: String, table: Any? = null) {}
                }

                fun cast(e: Engine) {
                    e.apply(name = "buff")
                }
                """,
            )
        val body = js.substringAfter("function cast(e)").substringBefore("\n}")
        // A skipped slot is `undefined` (which fires the JS default) and the trailing one is simply
        // absent — JS applies its own defaults. What matters is that "buff" is in the THIRD slot,
        // and that this is the member's dispatch, not the extension's free face.
        assertContains(
            body,
            """e.apply(undefined, undefined, "buff")""",
            message = "#210: a named argument keeps the slot its own overload gives it: " + js,
        )
    }

    @Test
    fun `issue 213 - a bound reference to an EXTENSION routes to its free face`() {
        // The js face of the lua bug: `recv::member` expanded to a MEMBER call unconditionally, so a
        // reference to an extension called a method the object does not have. A reference carries no
        // arguments, so the name-keyed routing a call site uses has nothing to classify with — the
        // frontend's own binding does.
        val js =
            transpileSource(
                """
                class Panel

                fun Panel.matches(name: String): Boolean = name.isEmpty()

                fun visible(p: Panel, names: List<String>): List<String> = names.filter(p::matches)
                """,
            )
        assertContains(
            js,
            "Panel_N_ext_matches(p,",
            message = "#213: the reference must expand to the extension's FREE face: " + js,
        )
        assertFalse(
            "p.matches(" in js,
            "#213: the member call is a TypeError — Panel has no such method: " + js,
        )
    }

    @Test
    fun `issue 230 - a bare implicit-this WRITE to a classpath-inherited property binds the receiver`() {
        // The WRITE half of the #197/#229 implicit-this family, live at pocket2's
        // AvatarAbilityButton.setGoldCost: `enabled = amount != -1`, `enabled` inherited from the
        // COMPILED Panel. An unrelated source class also declaring the name (ShopItem's wire
        // field) let project-wide name resolution "find" a symbol, which switched the
        // emission-side inherited-member leg (gated on resolving to NOTHING) off — the bare LHS
        // shipped as a silent JS GLOBAL write and the button never disabled. `visible`, with no
        // decoy anywhere in the project, kept that leg and qualified fine — why only SOME names
        // broke. The decision is core's: the lowering's bare-WRITE qualification carries the
        // classpath-inherited leg the bare READ has had since #197.
        val js =
            transpileSource(
                """
                import js.ExternWidget

                class ShopRow(var enabled: Boolean, var tag: String)

                class AbilityButton : ExternWidget() {
                    fun setGoldCost(amount: Int) {
                        enabled = amount != -1
                        visible = amount != -1
                        tag = "cost"
                    }
                }
                """,
            )
        assertContains(js, "this.enabled = ", false, "#230: the decoyed inherited write must bind this: " + js)
        // The decoy-free control: the shape that always worked keeps working.
        assertContains(js, "this.visible = ", false, "#230: the decoy-free write stays qualified: " + js)
        // A @set:NativeName inherited property is a setter CALL once qualified — never a field
        // write under the source name, and never an assignment to a getter call.
        assertContains(js, """this.SetWidgetTag("cost")""", false, "#230: the NativeName setter is a call: " + js)
        assertFalse(
            Regex("""(?m)^\s*(enabled|visible|tag)\s*=""").containsMatchIn(js),
            "#230: a bare LHS is a silent JS global write: " + js,
        )
    }

    @Test
    fun `issue 243 - a bare implicit-this read of an is-prefixed inherited accessor binds the receiver`() {
        // pocket2 hit this inside a `panorama.schedule(0.1f) { … }` callback — `if (!isValid)
        // return@schedule`, `isValid` inherited from the COMPILED Panel — and the emitted callback
        // read a bare `isValid`: a ReferenceError on every tick. The lambda is NOT the cause, which
        // is why the same read is asserted here inside a lambda AND in plain method position: an
        // `is`-prefixed Boolean is the one property shape whose JVM accessors are not the
        // capitalised name (`val isValid` → getter `isValid()`, `var isTracked` → setter
        // `setTracked()`), so the classpath-inherited probes — which formed `getIsValid`/`isIsValid`
        // and `setIsTracked` — reported the property ABSENT and left the reference bare. `title` is
        // the control: an ordinary name, found by the same probes, qualified all along.
        val js =
            transpileSource(
                """
                import js.ExternWidget

                class TipView : ExternWidget() {
                    fun defer(block: () -> Unit) {
                        block()
                    }

                    fun refresh() {
                        if (!isValid) return
                        if (title == "x") return
                        isTracked = true
                    }

                    fun refreshLater() {
                        defer {
                            if (!isValid) return@defer
                            if (title == "x") return@defer
                            isTracked = true
                            setHint()
                        }
                    }

                    fun setHint() {
                    }
                }
                """,
            )
        assertEquals(
            2,
            Regex("""!this\.IsValid\(\)""").findAll(js).count(),
            "#243: the is-prefixed inherited read must bind this in BOTH positions: " + js,
        )
        assertEquals(
            2,
            Regex("""this\.SetTracked\(true\)""").findAll(js).count(),
            "#243: the is-prefixed inherited write is a setter call on this: " + js,
        )
        // The control: an ordinary-named inherited accessor was never affected and stays qualified.
        assertEquals(
            2,
            Regex("""this\.GetTitle\(\)""").findAll(js).count(),
            "#243: the ordinary inherited read stays qualified: " + js,
        )
        assertFalse(
            Regex("""(?m)(^|[^.\w])isValid\b""").containsMatchIn(js),
            "#243: a bare isValid is an undefined free name — ReferenceError: " + js,
        )
        assertFalse(
            Regex("""(?m)^\s*isTracked\s*=""").containsMatchIn(js),
            "#243: a bare LHS is a silent JS global write: " + js,
        )
    }

    @Test
    fun `issue 246 - a 3-ary destructuring over a Triple stays an array pattern`() {
        // pocket2's shop diff, found in game: one chain destructuring the SAME Triple 1, 2 and 3
        // ways. `Triple(a, b, c)` emits the `[a, b, c]` literal `a to b` does, so the 1- and 2-ary
        // parameters were array patterns — and the 3-ary one was not, because the #147 rewrite was
        // gated on the ENTRY COUNT ("3+ entries can never be a pair/entry record"). It dispatched
        // `__ktox_d.component1()` on an array: `component1 is not a function`, one card into the
        // first refresh, and in panorama an uncaught throw takes the rest of the panel with it.
        val js =
            transpileSource(
                """
                class Offer(val offerId: Int, val enabled: Boolean)

                fun refresh(incoming: Map<String, Offer>, current: Map<String, Offer>): Int {
                    var replaced = 0
                    incoming.asSequence()
                        .map { (key, offer) -> Triple(key.length, offer, current[key]) }
                        .onEach { (index) -> replaced += index }
                        .filter { (_, newOffer) -> newOffer.enabled }
                        .forEach { (index, newOffer, oldOffer) ->
                            replaced += index + newOffer.offerId + (oldOffer?.offerId ?: 0)
                        }
                    return replaced
                }
                """,
            )
        // An array pattern, in the parameter or as the lambda's first statement.
        assertContains(js, "[index, newOffer, oldOffer]", message = "#246: the 3-ary parameter is a pattern: $js")
        // The controls — the arities that were always right, in the same chain over the same Triple.
        assertContains(js, "[index]", message = "#246: the 1-ary parameter is a pattern: $js")
        assertTrue(Regex("""\[(_|__ktox_u\d+), newOffer]""").containsMatchIn(js), "#246: the 2-ary parameter is a pattern: $js")
        assertFalse(
            js.contains("component1"),
            "#246: a Triple is an array and carries no componentN method: $js",
        )
    }

    @Test
    fun `issue 246 - a 3-ary destructuring over a componentN CLASS still dispatches componentN`() {
        // The other side of the same gate, and the shape #147 was reported for (pocket2's AiMoveOption
        // declares operator component1..3): a class instance is not an array, so its entries must read
        // through the methods it declares. An array pattern over one is `TypeError: … is not iterable`.
        val js =
            transpileSource(
                """
                class Option(val name: String, val power: Int, val speed: Int) {
                    operator fun component1(): String = name
                    operator fun component2(): Int = power
                    operator fun component3(): Int = speed
                }

                fun best(options: List<Option>): Int {
                    var total = 0
                    options.asSequence().forEach { (name, power, speed) -> total += power + speed + name.length }
                    return total
                }
                """,
            )
        assertContains(js, "const power = __ktox_d.component2();", message = "#246: class entries dispatch: $js")
        assertContains(js, "const speed = __ktox_d.component3();", message = "#246: class entries dispatch: $js")
        assertFalse(
            js.contains("([name, power, speed])"),
            "#246: a class instance must not be destructured as an array: $js",
        )
    }

    @Test
    fun `issue 247 - an extension PROPERTY on a source class emits a free getter both sides call`() {
        // pocket2's shop, found in game: `val ShopItem.asOffer` on a class the program declares.
        // The declaration emitted a receiverless `function getAsOffer()` whose body read `this`,
        // and NOTHING called it — every use site emitted the bare field read `offer.asOffer`,
        // `undefined` for every value. The shop rendered zero cards and no error was raised
        // anywhere, in either the console or the panorama log.
        val js =
            transpileSource(
                """
                open class ShopItem(var enabled: Boolean)

                open class GenericShopOffer(enabled: Boolean, val offerId: String, val unitId: String) : ShopItem(enabled)

                val ShopItem.asOffer: GenericShopOffer?
                    get() = (this as GenericShopOffer?).takeIf { !it?.offerId.isNullOrEmpty() }

                fun cards(slots: List<ShopItem>): Int = slots.count { it.asOffer != null }
                """,
            )
        assertContains(js, "function ShopItem_asOffer(self)", false, "#247: the getter takes the receiver: $js")
        assertContains(js, "ShopItem_asOffer(it)", false, "#247: the read calls the getter: $js")
        assertFalse(
            Regex("""\.asOffer\b""").containsMatchIn(js),
            "#247: a bare field read is undefined on every value: $js",
        )
        assertFalse(js.contains("function getAsOffer"), "#247: no receiverless getter: $js")
        // The receiver reaches the body as the PARAMETER. `this` inside a free function is the
        // module object (or undefined), which is what made the old shape unusable even if called.
        val getterBody = js.substringAfter("function ShopItem_asOffer(self)").substringBefore("\n}")
        assertContains(getterBody, "self", false, "#247: the body reads the parameter: $js")
        assertFalse(getterBody.contains("this"), "#247: the body must not read `this`: $js")
    }

    @Test
    fun `issue 247 - an extension FUNCTION on a source class keeps its free face, a MEMBER keeps its own`() {
        // The two controls for #247. The extension FUNCTION half was already right here (JS never
        // had a member face for extensions) — pinned so the property fix cannot regress it. And a
        // genuine MEMBER must stay a member: only extensions move.
        val js =
            transpileSource(
                """
                class ShopItem(var enabled: Boolean) {
                    val label: String
                        get() = "slot"
                }

                fun ShopItem.describe(prefix: String): String = prefix + enabled

                fun report(item: ShopItem): String = item.describe("p") + item.label
                """,
            )
        assertContains(js, "function ShopItem_N_ext_describe(self, prefix)", false, "#247: free face: $js")
        assertContains(js, "ShopItem_N_ext_describe(item, \"p\")", false, "#247: the call passes the receiver: $js")
        assertFalse(js.contains("item.describe("), "#247: never a method call on the value: $js")
        // The MEMBER control: a real member accessor stays a method ON the class.
        assertContains(js, "getLabel()", false, "#247: the member keeps its accessor: $js")
        assertContains(js, "item.getLabel()", false, "#247: the member read stays a member call: $js")
        assertFalse(js.contains("ShopItem_label"), "#247: a member must not move to a free face: $js")
    }

    @Test
    fun `issue 247 - an extension property IMPORTED from a jar reads as the same free getter`() {
        // The shape the bug was reported in: pocket2's panorama module reads `val ShopItem.asOffer`
        // across a module boundary (`import com.isycat.pocket.shared.asOffer`), so it never sees the
        // declaration — only the compiled facade. Core resolved that face to the free getter all
        // along; JS then rendered it as `slot.WireSlot_slotOffer()`, a method on a plain wire object,
        // which is a TypeError the moment anything reads it.
        val js =
            transpileSource(
                """
                import com.isycat.ktox.js.fixtures.WireSlot
                import com.isycat.ktox.js.fixtures.slotOffer

                fun label(slot: WireSlot): String = slot.slotOffer ?: "-"
                """,
            )
        assertContains(js, "WireSlot_slotOffer(slot)", false, "#247: the jar face is the free getter: $js")
        assertFalse(js.contains("slot.WireSlot_slotOffer"), "#247: never a method call on the value: $js")
        assertFalse(js.contains("slot.slotOffer"), "#247: never a bare field read: $js")
    }
    // ── #248: data-class members, destructuring routing and structural `==` ──────────────────

    /** Transpiles for the V8 target — an inline script, no import/require to resolve. */
    private fun transpileForNode(source: String): String {
        val v8 = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return v8.transpile(file, allSourceFiles = listOf(file))
        } finally {
            v8.close()
        }
    }

    /** Runs [js] on V8 with [checks] appended; a non-zero exit is the failure. */
    private fun runNode(
        js: String,
        checks: String,
    ) {
        // The runtime first, as every JS target loads it: a lowering may call one of its helpers.
        val script =
            "\"use strict\";\nconst assert = require(\"node:assert/strict\");\n\n" + KtoxJsRuntime.all +
                "\n\n$js\n\n$checks\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "the emitted JS did not satisfy the Kotlin contract:\n${result.output}\n\n$script")
    }

    @Test
    fun `issue 248 - a data class emits equals, toString, copy and componentN`() {
        // This emitter had NO isData() branch at all — its own KDoc claimed "data class -> class with
        // toString() and equals()" and none of the four existed. Every one is reachable from ordinary
        // Kotlin: `row.copy(a = 2)` was `row.copy is not a function`, `"$row"` printed
        // `[object Object]`, and the destructuring lowering's `__ktox_d.component1()` threw one card
        // into a shop refresh. ktox-lua is the reference for WHAT to synthesize.
        val js =
            transpileSource(
                """
                data class Row(val a: Int, val b: String)
                """,
            )
        assertContains(js, "equals(other) {", message = "#248: equals is synthesized: $js")
        assertContains(js, "return this.a === other.a && this.b === other.b;", message = "#248: field-wise: $js")
        // Each field prints as Kotlin prints it (a list field is "[a, b]", not "a,b").
        assertContains(js, "return `Row(a=\${ktox_toString(this.a)}, b=\${ktox_toString(this.b)})`;", message = "#248: toString: $js")
        // copy() takes per-field defaults read off the receiver, so an omitted slot keeps its value.
        assertContains(js, "copy(a = this.a, b = this.b) {", message = "#248: copy defaults: $js")
        assertContains(js, "return new Row(a, b);", message = "#248: copy rebuilds: $js")
        assertContains(js, "component1() {", message = "#248: component1: $js")
        assertContains(js, "return this.b;", message = "#248: component2 reads the 2nd field: $js")
    }

    @Test
    fun `issue 248 - a data class member the class DECLARES is not synthesized twice, and NativeName fields are honoured`() {
        val js =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                data class Item(@NativeName("item_name") val name: String) {
                    override fun toString(): String = "Item[" + name + "]"
                    override fun equals(other: Any?): Boolean = other is Item && other.name == name
                    override fun hashCode(): Int = name.length
                }
                """,
            )
        // One toString, one equals — the declared ones. Anchored to METHOD position: the comparer's
        // body legitimately mentions `a.equals(b)`, and a bare name count would read that as a second
        // declaration.
        assertEquals(1, Regex("""(?m)^ {4}toString\(\) \{""").findAll(js).count(), "#248: one toString: $js")
        assertEquals(1, Regex("""(?m)^ {4}equals\(other\) \{""").findAll(js).count(), "#248: one equals: $js")
        // A renamed ctor param is STORED under its native key, so every synthesized member must READ
        // that key. Reading the source name yields undefined: copy() would drop the field and
        // componentN would answer undefined, silently.
        assertContains(js, "copy(name = this.item_name) {", message = "#248: copy reads the native key: $js")
        assertContains(js, "return this.item_name;", message = "#248: componentN reads the native key: $js")
    }

    @Test
    fun `issue 248 - a data class destructures at EVERY arity, in the lambda form and the statement form`() {
        // The statement form was `const [a, b, c] = row` — an ARRAY PATTERN against a class instance,
        // which is `TypeError: row is not iterable`, and in panorama an uncaught throw abandons the rest
        // of the script. The lambda form dispatched componentN correctly but the methods did not exist.
        val js =
            transpileSource(
                """
                data class Row2(val a: Int, val b: Int)
                data class Row3(val a: Int, val b: Int, val c: Int)

                fun lambda2(rows: List<Row2>): Int {
                    var t = 0
                    rows.forEach { (a, b) -> t += a + b }
                    return t
                }

                fun lambda3(rows: List<Row3>): Int {
                    var t = 0
                    rows.forEach { (a, b, c) -> t += a + b + c }
                    return t
                }

                fun statement3(r: Row3): Int {
                    val (a, b, c) = r
                    return a + b + c
                }

                fun loop3(rows: List<Row3>): Int {
                    var t = 0
                    for ((a, b, c) in rows) t += a + b + c
                    return t
                }

                fun twoInOneBlock(r: Row2, s: Row2): Int {
                    val (a, b) = r
                    val (c, d) = s
                    return a + b + c + d
                }
                """,
            )
        assertContains(js, "const a = __ktox_d.component1();", message = "#248: lambda arity 1: $js")
        assertContains(js, "const c = __ktox_d.component3();", message = "#248: lambda arity 3: $js")
        assertContains(js, "const __ktox_d1 = r;", message = "#248: the statement binds the value once: $js")
        assertContains(js, "const a = __ktox_d1.component1();", message = "#248: statement arity 1: $js")
        assertContains(js, "const c = __ktox_d1.component3();", message = "#248: statement arity 3: $js")
        assertContains(js, "for (const __ktox_d of rows)", message = "#248: the loop binds the element: $js")
        assertFalse(
            js.contains("const [a, b, c] = r"),
            "#248: a class instance is not iterable — an array pattern is a TypeError: $js",
        )
        // Two statement destructurings in ONE block must get DISTINCT temps: a repeated `const
        // __ktox_d` is `SyntaxError: Identifier '__ktox_d' has already been declared`, which fails the
        // whole file to parse and takes every other function in it down.
        assertContains(js, "const __ktox_d2 = r;", message = "#248: first temp in the block: $js")
        assertContains(js, "const __ktox_d3 = s;", message = "#248: second temp in the block: $js")
    }

    @Test
    fun `issue 248 - every stdlib record still destructures POSITIONALLY, in both forms`() {
        // The routing control for #147/#246, extended to the statement form. A Pair, a Triple, a
        // Map.Entry, an IndexedValue and a List are all ARRAYS here and carry no componentN method, so
        // each must stay an array pattern — this is what stops the class fix going one type too wide.
        val js =
            transpileSource(
                """
                fun pairLambda(xs: List<Pair<Int, Int>>): Int {
                    var t = 0
                    xs.forEach { (a, b) -> t += a + b }
                    return t
                }

                fun pairStatement(p: Pair<Int, Int>): Int {
                    val (a, b) = p
                    return a + b
                }

                fun tripleStatement(p: Triple<Int, Int, Int>): Int {
                    val (a, b, c) = p
                    return a + b + c
                }

                fun entryLoop(m: Map<String, Int>): Int {
                    var t = 0
                    for ((k, v) in m) t += k.length + v
                    return t
                }

                fun entryForEach(m: Map<String, Int>): Int {
                    var t = 0
                    m.forEach { (k, v) -> t += k.length + v }
                    return t
                }

                fun indexedLambda(xs: List<String>): Int {
                    var t = 0
                    xs.withIndex().forEach { (i, s) -> t += i + s.length }
                    return t
                }

                fun indexedStatement(v: IndexedValue<String>): Int {
                    val (i, s) = v
                    return i + s.length
                }

                fun listStatement(xs: List<Int>): Int {
                    val (a, b) = xs
                    return a + b
                }
                """,
            )
        assertFalse(js.contains("component1"), "#248: no stdlib record carries a componentN method: $js")
        assertContains(js, "xs.forEach(([a, b]) =>", message = "#248: the pair lambda is a pattern: $js")
        assertContains(js, "const [a, b] = p;", message = "#248: the pair statement is a pattern: $js")
        assertContains(js, "const [a, b, c] = p;", message = "#248: the triple statement is a pattern: $js")
        assertContains(js, "const [i, s] = v;", message = "#248: IndexedValue is a pattern: $js")
        // A List is a pattern too, over ktox_destructure: Kotlin's componentN of a list throws for a short one.
        assertContains(js, "const [a, b] = ktox_destructure(xs, 2);", message = "#248: a List is a pattern: $js")
        assertContains(js, "for (const [k, v] of m)", message = "#248: the entry loop is a pattern: $js")
        assertContains(js, "forEach(([k, v]) =>", message = "#248: the entry callback is a pattern: $js")
    }

    @Test
    fun `issue 248 - a class DECLARING operator componentN dispatches its own methods, in both forms`() {
        val js =
            transpileSource(
                """
                class Opt(val name: String, val power: Int) {
                    operator fun component1(): String = name
                    operator fun component2(): Int = power
                }

                fun lambda(options: List<Opt>): Int {
                    var t = 0
                    options.forEach { (n, p) -> t += n.length + p }
                    return t
                }

                fun statement(o: Opt): Int {
                    val (n, p) = o
                    return n.length + p
                }
                """,
            )
        assertContains(js, "const n = __ktox_d.component1();", message = "#248: declared componentN, lambda: $js")
        assertContains(js, "const n = __ktox_d1.component1();", message = "#248: declared componentN, statement: $js")
        assertFalse(js.contains("const [n, p] = o"), "#248: an instance is not iterable: $js")
    }

    @Test
    fun `issue 248 - an EXPLICIT componentN is a member call on a record and a build failure on an untyped receiver`() {
        val js =
            transpileSource(
                """
                data class Row3(val a: Int, val b: Int, val c: Int)

                fun onRecord(r: Row3): Int = r.component1() + r.component2() + r.component3()

                fun onEntry(e: Map.Entry<String, Int>): Int = e.component1().length + e.component2()
                """,
            )
        assertContains(
            js,
            "return ((((r.component1() + r.component2()) | 0) + r.component3()) | 0);",
            message = "#248: a declared record's componentN is a member call: $js",
        )
        assertContains(js, "return ((e[0].length + e[1]) | 0);", message = "#248: an entry's componentN is an index read: $js")
        // An UNTYPED receiver is neither shape. Emitting the member call blind is the #234 shape: it
        // parses, and it is `componentN is not a function` the first time it runs. Rejected at EVERY
        // arity — the lua guard's registry named only 1 and 2, and this emitter rejected none at all.
        for (arity in 1..3) {
            val failure =
                assertFailsWith<KtoxUnsupportedException> {
                    transpileSource("fun f(v: NotDeclaredAnywhere): Int = v.component$arity()")
                }
            assertContains(
                failure.message ?: "",
                "'component$arity' on a receiver ktox cannot type",
                message = "#248: arity $arity must be rejected like the others",
            )
        }
    }

    @Test
    fun `issue 248 - == on a data class compares by VALUE, including a value that never met the constructor`() {
        // `==` emitted `===` unconditionally, so a data class's structural equality was reference
        // identity: pocket2's shop diff called every refresh changed. The comparer is a FREE function on
        // the class rather than `a.equals(b)`, because a wire snapshot arrives as a plain object with no
        // methods and comparing one against the previous snapshot is the actual use case.
        val js =
            transpileSource(
                """
                data class Offer(val id: Int, val prices: List<Int>, val nested: Offer?)

                fun same(a: Offer, b: Offer): Boolean = a == b
                fun different(a: Offer, b: Offer): Boolean = a != b
                fun nullCheck(a: Offer?): Boolean = a == null
                """,
            )
        assertContains(js, "return Offer.__ktox_eq(a, b);", message = "#248: `==` routes to the comparer: $js")
        assertContains(js, "return !Offer.__ktox_eq(a, b);", message = "#248: `!=` negates it: $js")
        // A non-nullable scalar field keeps `===`; a list and a nested record go through the UNTYPED
        // walk, so the compare is DEEP through both. The walk, not the typed entry: a field is a value
        // whose type nothing named, and routing it at the entry would compare a list through this
        // class's own equality (#252).
        assertContains(
            js,
            "return this.id === other.id && Offer.__ktox_deep(this.prices, other.prices) && " +
                "Offer.__ktox_deep(this.nested, other.nested);",
            message = "#248: the field rule: $js",
        )
        // A null CHECK is still the loose null comparison #51 established, not a comparer call.
        assertContains(js, "return a == null;", message = "#248: `== null` stays a null check: $js")
        assertFalse(js.contains("equals(other) { return this === other"), "#248: never identity: $js")

        // And the RUNTIME contract, which is the whole point of the shape.
        val runnable =
            transpileForNode(
                """
                data class Offer(val id: Int, val prices: List<Int>, val nested: Offer?)

                fun same(a: Offer, b: Offer): Boolean = a == b
                """,
            )
        runNode(
            runnable,
            """
            const constructed = new Offer(1, [10, 20], null);
            // A WIRE record: no constructor, no prototype, and its List field arrived from the engine
            // as a 1-based object rather than an array.
            const wire = { id: 1, prices: { 1: 10, 2: 20 }, nested: null };
            assert.strictEqual(same(constructed, new Offer(1, [10, 20], null)), true, "constructed pair");
            assert.strictEqual(same(wire, { id: 1, prices: { 1: 10, 2: 20 }, nested: null }), true, "wire pair");
            assert.strictEqual(same(wire, { id: 1, prices: { 1: 10, 2: 99 }, nested: null }), false, "deep list");
            assert.strictEqual(same(constructed, new Offer(2, [10, 20], null)), false, "scalar field");
            assert.strictEqual(same(null, null), true, "null == null");
            assert.strictEqual(same(null, constructed), false, "one null side");
            // undefined is null here (#51): a wire record's MISSING field must equal an explicit null.
            assert.strictEqual(same({ id: 1, prices: [] }, { id: 1, prices: [], nested: null }), true, "undefined");
            assert.strictEqual(
                same(new Offer(1, [], new Offer(2, [], null)), new Offer(1, [], new Offer(2, [], null))),
                true,
                "nested record",
            );
            assert.strictEqual(
                same(new Offer(1, [], new Offer(2, [], null)), new Offer(1, [], new Offer(3, [], null))),
                false,
                "nested record differs",
            );
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 248 - a hand-written equals decides ==, and a plain class keeps identity`() {
        // An `override fun equals` in this backend was dead code the moment it was written: `==`
        // emitted `===` and never called it. A class with NEITHER data nor an override has identity
        // semantics in Kotlin too and must keep `===` — deep-comparing an engine handle field by field
        // would call two DIFFERENT handles equal.
        val js =
            transpileSource(
                """
                class Handmade(val id: Int) {
                    override fun equals(other: Any?): Boolean = other is Handmade && other.id == id
                    override fun hashCode(): Int = id
                }

                class Plain(val id: Int)

                fun handmade(a: Handmade, b: Handmade): Boolean = a == b
                fun plain(a: Plain, b: Plain): Boolean = a == b
                fun ints(a: Int, b: Int): Boolean = a === b
                """,
            )
        assertContains(js, "return Handmade.__ktox_eq(a, b);", message = "#248: an override routes too: $js")
        assertContains(js, "Handmade.__ktox_eq = function (a, b)", message = "#248: the comparer is emitted: $js")
        assertFalse(js.contains("Plain.__ktox_eq"), "#248: a plain class emits no comparer: $js")
        val plainBody = js.substringAfter("function plain(a, b)").substringBefore("\n}")
        assertContains(plainBody, "return a === b;", false, "#248: a plain class keeps identity: $js")

        val runnable =
            transpileForNode(
                """
                class Handmade(val id: Int) {
                    override fun equals(other: Any?): Boolean = other is Handmade && other.id == id
                    override fun hashCode(): Int = id
                }

                class Plain(val id: Int)

                fun handmade(a: Handmade, b: Handmade): Boolean = a == b
                fun plain(a: Plain, b: Plain): Boolean = a == b
                """,
            )
        runNode(
            runnable,
            """
            assert.strictEqual(handmade(new Handmade(7), new Handmade(7)), true, "the override decides");
            assert.strictEqual(handmade(new Handmade(7), new Handmade(8)), false, "and it decides both ways");
            assert.strictEqual(plain(new Plain(7), new Plain(7)), false, "a plain class is identity");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 250 - a destructured lambda operand keeps its structural equality`() {
        // The shape pocket2's shop diff is written in. The componentN rewrite replaces a destructured
        // lambda parameter with synthesized locals the binding context knows nothing about, so both
        // operands' TYPES were gone by the time `==` was rendered — the hand-written comparer was
        // emitted and never called, and the comparison fell back to identity. Two snapshots of one
        // unchanged wire value then compared UNEQUAL and every card was rebuilt on every push.
        val js =
            transpileSource(
                """
                open class Offer(val id: String, val cost: Int) {
                    override fun equals(other: Any?): Boolean {
                        val that = (other as Offer?) ?: return false
                        return id == that.id && cost == that.cost
                    }
                }

                fun changed(rows: List<Triple<Int, Offer?, Offer?>>): List<Triple<Int, Offer?, Offer?>> =
                    rows.filter { (_, now, before) -> now != before }
                """,
            )
        assertContains(js, "Offer.__ktox_eq(", message = "#250: the destructured operands still route: $js")
        assertFalse(
            js.contains("now !== before"),
            "#250: identity is not the answer for a type that declares equality: $js",
        )
    }

    @Test
    fun `issue 252 - a bare record is compared by the class's DECLARED equality`() {
        // The values pocket2's shop compares carry no methods: an offer read off the wire is a plain
        // object, so the reachable-equals leg cannot fire and the comparison fell through to a generic
        // key walk. Two things were wrong with that. The declared equality of the very type the call
        // site named was ignored — the shop's `equals` deliberately leaves `types` out, and the walk
        // put it back — and the walk is gated on the value's PROTOTYPE, which an engine-built object
        // does not control.
        val js =
            transpileSource(
                """
                class Offer(val id: String, val cost: Int) {
                    override fun equals(other: Any?): Boolean {
                        val that = (other as Offer?) ?: return false
                        return id == that.id && cost == that.cost
                    }
                    override fun hashCode(): Int = cost
                }

                fun same(a: Offer, b: Offer): Boolean = a == b
                """,
            )
        assertContains(
            js,
            "if (Offer.prototype && typeof Offer.prototype.equals === \"function\")",
            message = "#252: the class's own equality is a leg of its comparer: $js",
        )

        val runnable =
            transpileForNode(
                """
                class Offer(val id: String, val cost: Int) {
                    override fun equals(other: Any?): Boolean {
                        val that = (other as Offer?) ?: return false
                        return id == that.id && cost == that.cost
                    }
                    override fun hashCode(): Int = cost
                }

                fun same(a: Offer, b: Offer): Boolean = a == b
                """,
            )
        runNode(
            runnable,
            """
            // A WIRE record: a plain object, no prototype methods, and an UNDECLARED extra field the
            // class never mentions (the shop's `types` arrives exactly like this).
            const wire = (cost, extra) => ({ id: "o1", cost: cost, types: extra });
            assert.strictEqual(same(wire(3, { 1: 4 }), wire(3, { 1: 4 })), true, "same declared fields are equal");
            assert.strictEqual(
              same(wire(3, { 1: 4 }), wire(3, { 1: 9 })),
              true,
              "a field the class does not declare cannot make two offers differ",
            );
            assert.strictEqual(same(wire(3, { 1: 4 }), wire(4, { 1: 4 })), false, "a declared field does");
            // And a prototype the value did not choose is no longer the gate.
            const nullProto = (cost) => Object.assign(Object.create(null), { id: "o1", cost: cost });
            assert.strictEqual(same(nullProto(3), nullProto(3)), true, "a null-prototype record still compares");
            assert.strictEqual(same(nullProto(3), wire(3, null)), true, "and mixes with a plain one");
            """.trimIndent(),
        )
    }
    // ── #253: `Type::member` is the member ACCESS, lowered ───────────────────────────────────

    @Test
    fun `issue 253 - an unbound member reference is lowered to the access it names`() {
        // `card.offerId.takeUnless(String::isEmpty)` FAILED THE BUILD here: core rejects an unbound
        // member reference and this module overrode only the EXTENSION case. A receiver-taking
        // wrapper would not have been a fix either — `(recv, ...args) => recv.isEmpty(...args)` is a
        // TypeError on a JS string, and a `@get:NativeName` member needs its engine accessor. The
        // member's own rendering is the answer, so the reference lowers to the access.
        val js =
            transpileSource(
                """
                import js.ExternWidget

                class Card(val offerId: String) {
                    fun ready(): Boolean = offerId.isEmpty()
                }

                fun blanks(names: List<String>): List<String> = names.filter(String::isEmpty)

                fun lengths(names: List<String>): List<Int> = names.map(String::length)

                fun shout(names: List<String>): List<String> = names.map(String::uppercase)

                fun ids(cards: List<Card>): List<String> = cards.map(Card::offerId)

                fun ready(cards: List<Card>): List<Card> = cards.filter(Card::ready)

                fun titles(widgets: List<ExternWidget>): List<String> = widgets.map(ExternWidget::title)
                """,
            )
        // A stdlib-mapped member FUNCTION takes the mapping, exactly as `{ it.isEmpty() }` does.
        assertContains(js, "return (__ktox_r.length === 0);", message = "#253: the stdlib mapping: $js")
        assertContains(js, "return __ktox_r.toUpperCase();", message = "#253: and for every mapping: $js")
        // A stdlib PROPERTY is the property its read lowers to.
        assertContains(js, "return __ktox_r.length;", message = "#253: the stdlib property lowering: $js")
        // A source FIELD is a field read, not a call.
        assertContains(js, "return __ktox_r.offerId;", message = "#253: a field stays a field: $js")
        // A source METHOD keeps its call.
        assertContains(js, "return __ktox_r.ready();", message = "#253: a source method is called: $js")
        // And a `@get:NativeName` accessor is the engine accessor CALL.
        assertContains(js, "return __ktox_r.GetTitle();", message = "#253: the accessor rename: $js")
        assertFalse(js.contains("__ktox_r.isEmpty"), "#253: a JS string has no isEmpty method: $js")
        assertFalse(js.contains("__ktox_r.uppercase"), "#253: nor an uppercase one: $js")
        assertFalse(js.contains("__ktox_r.title"), "#253: the source accessor name is undefined: $js")

        // And the RUNTIME contract, which the build failure was hiding.
        val runnable =
            transpileForNode(
                """
                fun blanks(names: List<String>): List<String> = names.filter(String::isEmpty)

                fun lengths(names: List<String>): List<Int> = names.map(String::length)

                fun offerOf(id: String): String? = id.takeUnless(String::isEmpty)
                """,
            )
        runNode(
            runnable,
            """
            assert.deepStrictEqual(blanks(["", "a"]), [""], "filter(String::isEmpty) keeps exactly the blank");
            assert.deepStrictEqual(lengths(["abc"]), [3], "map(String::length) measures");
            assert.strictEqual(offerOf("o1"), "o1", "a set id survives takeUnless");
            assert.strictEqual(offerOf(""), null, "a blank id is dropped");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 253 - the BOUND and OBJECT reference forms are untouched`() {
        // Only the TYPE-qualified form lowers. A bound `recv::member` still expands to the wrapper
        // that closes over its receiver, and an object member is still the detached static.
        val js =
            transpileSource(
                """
                class Card(val offerId: String) {
                    fun matches(name: String): Boolean = name == offerId
                }

                object Cards {
                    fun isSet(card: Card): Boolean = card.offerId.isNotEmpty()
                }

                fun named(card: Card, names: List<String>): List<String> = names.filter(card::matches)

                fun set(cards: List<Card>): List<Card> = cards.filter(Cards::isSet)
                """,
            )
        assertContains(js, "card.matches(", message = "#253: a bound reference keeps its receiver: $js")
        assertContains(js, "Cards.isSet", message = "#253: an object member stays a static: $js")
        assertFalse(js.contains("__ktox_r"), "#253: nothing else grows a synthesized receiver: $js")
    }
    // ── #238: the coercion family and the range operators on EVERY call path ─────────────────

    /** The range helpers panorama's lib provides; declared here so a missing global is never the defect. */
    private val rangeHelpers =
        """
        function ktox_rangeTo(a, b) { const t = []; for (let i = a; i <= b; i++) t.push(i); return t; }
        function ktox_rangeUntil(a, b) { const t = []; for (let i = a; i < b; i++) t.push(i); return t; }
        function ktox_rangeDownTo(a, b) { const t = []; for (let i = a; i >= b; i--) t.push(i); return t; }
        """.trimIndent()

    @Test
    fun `issue 238 - coerceIn over a literal RANGE clamps to both bounds`() {
        // The `coerceIn(range)` overload was unlowered, and the emitter's own `argAt(1, "0")` default
        // invented a HIGH BOUND OF ZERO: `Math.min(Math.max(x, ktox_rangeTo(1, 9)), 0)` — NaN for every
        // input, silently, on the one call shape a bounds check is most often written in.
        val js =
            transpileSource(
                """
                fun closed(x: Int): Int = x.coerceIn(1..9)

                fun halfOpen(x: Int): Int = x.coerceIn(0 until 10)
                """,
            )
        assertContains(js, "Math.min(Math.max(x, 1), 9)", message = "#238: both bounds are numbers: $js")
        assertFalse(js.contains("ktox_rangeTo(1, 9)"), "#238: the range must not be a bound: $js")

        runNode(
            transpileForNode(
                """
                fun closed(x: Int): Int = x.coerceIn(1..9)

                fun halfOpen(x: Int): Int = x.coerceIn(0 until 10)

                fun atLeast(x: Int?): Int? = x?.coerceAtLeast(1)
                """,
            ),
            """
            assert.strictEqual(closed(99), 9, "clamped to the high bound");
            assert.strictEqual(closed(-5), 1, "clamped to the low bound");
            assert.strictEqual(closed(5), 5, "an in-range value passes through");
            assert.strictEqual(halfOpen(99), 9, "an exclusive high bound is one less");
            assert.strictEqual(atLeast(-4), 1, "the safe path clamps");
            assert.strictEqual(atLeast(null), null, "and still answers null for null");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 238 - a NON-NUMERIC Comparable coerce is rejected, not routed to a math op`() {
        // `s.coerceAtLeast("b")` is legal Kotlin on any Comparable and emitted `Math.max(s, "b")` —
        // NaN, no error, no warning. No target has a generic comparison clamp, so it is refused.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource("""fun pick(s: String): String = s.coerceAtLeast("b")""")
            }
        assertContains(failure.message ?: "", "coerceAtLeast", false, "#238: the message names the call")
        assertContains(failure.message ?: "", "Test.kt", false, "#238: the message names the file")
    }

    @Test
    fun `issue 238 - coerceIn over a NON-LITERAL range is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource("fun clampTo(x: Int, r: IntRange): Int = x.coerceIn(r)")
            }
        assertContains(failure.message ?: "", "coerceIn", false, "#238: the message names the call")
    }

    @Test
    fun `issue 238 - a stepped numeric for-loop emits a parseable loop`() {
        // `for (i in 0 until n step 2)` emitted `for (const i of ktox_rangeUntil(0, n) step 2)` — a
        // SyntaxError, so the whole emitted file failed to parse and every function in it was lost.
        // `KotlinInfix.STEP` was referenced by ktox-lua and ktox-cpp and by nothing in ktox-js: one
        // decision, duplicated per backend, and one backend simply forgot it.
        val js =
            transpileSource(
                """
                fun evens(n: Int): Int {
                    var t = 0
                    for (i in 0 until n step 2) t += i
                    return t
                }

                fun odds(n: Int): Int {
                    var t = 0
                    for (i in n downTo 1 step 2) t += i
                    return t
                }
                """,
            )
        assertContains(js, "for (let i = 0; i < n; i += 2)", message = "#238: the stepped loop is numeric: $js")
        assertContains(js, "for (let i = n; i >= 1; i -= 2)", message = "#238: a stepped downTo steps down: $js")
        assertFalse(js.contains(" step "), "#238: `step` is not JavaScript: $js")

        runNode(
            transpileForNode(
                """
                fun evens(n: Int): Int {
                    var t = 0
                    for (i in 0 until n step 2) t += i
                    return t
                }

                fun odds(n: Int): Int {
                    var t = 0
                    for (i in n downTo 1 step 2) t += i
                    return t
                }

                fun exclusive(n: Int): Int {
                    var t = 0
                    for (i in 0..<n) t += i
                    return t
                }
                """,
            ),
            """
            assert.strictEqual(evens(6), 6, "0+2+4");
            assert.strictEqual(odds(5), 9, "5+3+1");
            assert.strictEqual(exclusive(4), 6, "0+1+2+3");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 238 - the CALL spelling of until, downTo and rangeTo is the infix spelling`() {
        // `0.until(n)` emitted verbatim — `0.until(n)` is a SyntaxError in JS too — and `n.downTo(0)`
        // was `n.downTo is not a function`. Both spellings are the same function; core normalizes.
        val js =
            transpileSource(
                """
                fun sumUntil(n: Int): Int {
                    var t = 0
                    for (i in 0.until(n)) t += i
                    return t
                }

                fun untilValue(n: Int): IntRange = 0.until(n)
                """,
            )
        assertContains(js, "for (let i = 0; i < n; i++)", message = "#238: the call form is the same loop: $js")
        assertContains(js, "ktox_rangeUntil(0, n)", message = "#238: the value form is the helper: $js")
        assertFalse(js.contains("0.until"), "#238: never emitted verbatim: $js")

        runNode(
            transpileForNode(
                """
                fun sumUntil(n: Int): Int {
                    var t = 0
                    for (i in 0.until(n)) t += i
                    return t
                }

                fun sumDown(n: Int): Int {
                    var t = 0
                    for (i in n.downTo(1)) t += i
                    return t
                }

                fun sumTo(n: Int): Int {
                    var t = 0
                    for (i in 1.rangeTo(n)) t += i
                    return t
                }

                fun untilValue(n: Int): IntRange = 0.until(n)
                """,
            ),
            """
            $rangeHelpers
            assert.strictEqual(sumUntil(4), 6, "0+1+2+3");
            assert.strictEqual(sumDown(3), 6, "3+2+1");
            assert.strictEqual(sumTo(3), 6, "1+2+3");
            assert.deepStrictEqual(untilValue(3), [0, 1, 2], "the value form is the range");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 238 - a stepped range VALUE is every step-th value of the range, in both spellings`() {
        // Outside a loop, the infix spelling used to survive verbatim (not even parseable) and the call form named a
        // member an array does not have; the value form was then refused. It is the runtime's ktox_rangeStep over
        // the range's array now (core's STEPPED_RANGE_VALUE), and the named spelling is the infix one (core rewrites it).
        for (source in listOf(
            "fun r(n: Int) = 0 until n step 2",
            "fun r(n: Int) = (0 until n).step(2)",
        )) {
            val js = transpileSource(source)
            // The named spelling keeps the parentheses it was written with around the range.
            assertContains(js, "ktox_rangeStep(", false, "#238: `$source` steps the range's values:\n$js")
            assertContains(js, "ktox_rangeUntil(0, n)", false, "#238: `$source` steps the range's values:\n$js")
        }
    }

    @Test
    fun `issue 237 - an instance check against an EXTERN interface is rejected here too`() {
        // The decision is CORE's, so both targets refuse it: a Kotlin interface whose definition is
        // suppressed has no runtime identity in a JS prototype chain either — `x instanceof PocketMove`
        // names a binding nothing declares. js already refused `filterIsInstance` for want of a
        // lowering; the `is` / `as?` twins used to compile and answer false for every value.
        val externAbilities =
            """
            @NativeName("PocketMove")
            interface PocketMove {
                @NativeName("GetAbilityName")
                fun getAbilityName(): String = externalSource()
            }

            class RealMove : PocketMove {
                override fun getAbilityName(): String = "tackle"
            }
            """
        for (construct in listOf(
            "fun check(x: Any): Boolean = x is PocketMove",
            "fun cast(x: Any): String = (x as? PocketMove)?.getAbilityName() ?: \"not\"",
            "fun moves(xs: List<Any>): List<PocketMove> = xs.filterIsInstance<PocketMove>()",
        )) {
            val failure =
                assertFailsWith<KtoxUnsupportedException>("#237: `$construct` must be rejected") {
                    transpileSource(externAbilities + "\n\n" + construct)
                }
            assertContains(
                failure.message ?: "",
                "PocketMove",
                message = "#237: the rejection must name the classifier for `$construct`",
            )
        }
    }

    // ── #235: the rest of the String surface ─────────────────────────────────────────────────

    @Test
    fun `issue 235 - the String and Char surface answers what Kotlin answers, under node`() {
        // Executed rather than string-matched, because the whole defect was output that LOOKS right:
        // twenty JS spellings answered plausible WRONG values (`trim('x')` gave the receiver back,
        // `indexOf(x, ignoreCase = true)` gave -1, `reversed()` gave an array of characters) and
        // thirty-eight more parsed clean and were a TypeError at first use.
        //
        // The lua twin runs the same shapes; `replaceFirstChar` is the one pocket2 already ships.
        val js =
            transpileForNode(
                """
                fun titleCase(name: String): String = name.replaceFirstChar { c -> c.uppercase() }
                fun digits(s: String): String = s.filter { c -> c.isDigit() }
                fun codes(s: String): Int = s.sumOf { c -> c.code }
                fun backwards(s: String): String = s.reversed()
                fun chunks(s: String): String = s.chunked(2).joinToString("|")
                fun stripped(s: String): String = s.trim('x')
                fun found(s: String): Int = s.indexOf("x", ignoreCase = true)
                fun starts(s: String): Boolean = s.startsWith("AB", ignoreCase = true)
                fun parts(s: String): String = s.split("1", "2").joinToString("|")
                fun capped(s: String): String = s.split("_", limit = 2).joinToString("|")
                fun hex(s: String): Int = s.toInt(16)
                fun tooBig(s: String): Int? = s.toIntOrNull()
                """,
            )
        runNode(
            js,
            """
            assert.strictEqual(titleCase("ability_name"), "Ability_name", "replaceFirstChar (live in pocket2)");
            assert.strictEqual(titleCase(""), "", "an empty receiver is unchanged");
            assert.strictEqual(digits("a1b2"), "12", "filter answers a String, and it.isDigit() resolves");
            assert.strictEqual(codes("ab"), 195, "a Char's code is a number");
            assert.strictEqual(backwards("abc"), "cba", "reversed answers a String, not an array");
            assert.strictEqual(chunks("abcdef"), "ab|cd|ef", "chunked answers Strings");
            assert.strictEqual(stripped("xxaxx"), "a", "trim's Char argument is not dropped");
            assert.strictEqual(found("aXbXc"), 1, "ignoreCase is not a search position");
            assert.strictEqual(starts("abc"), true, "startsWith honours ignoreCase");
            assert.strictEqual(parts("a1b2c"), "a|b|c", "every vararg delimiter splits");
            // Kotlin's limit keeps the REMAINDER in the last part; JS's own split truncates it.
            assert.strictEqual(capped("a_b_c"), "a|b_c", "split's limit keeps the remainder");
            assert.strictEqual(hex("ff"), 255, "toInt honours its radix");
            assert.strictEqual(tooBig("2147483648"), null, "an Int parse answers null outside 32 bits");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 235 - replace with a Regex answers Kotlin's, through the runtime's Regex`() {
        val js = transpileSource("""fun f(s: String) = s.replace(Regex("[0-9]"), "#")""")
        runNode(
            js.lines().filterNot { it.startsWith("import ") }.joinToString("\n"),
            """assert.strictEqual(f("a1b22"), "a#b##", "#235: the runtime's Regex replaces every match");""",
        )
    }

    @Test
    fun `issue 235 - a member with no faithful JS answer fails the BUILD`() {
        // The loud half. Each of these used to emit clean JS that throws the first time it runs —
        // which in panorama abandons the rest of the script, taking the panel and its caller with it.
        // (`s.replace(Regex(...), "#")` was here while no target had a Regex object; the runtime's Regex answers it now -
        // see the executing twin below. `s.substring(1..2)` was here while nothing lowered the range; core writes the
        // two-Int overload it is, and the conformance corpus runs it.)
        for (source in
            listOf(
                """fun f(c: Char) = c.category""",
            )
        ) {
            val thrown =
                assertFailsWith<KtoxUnsupportedException>("#235: `$source` must not emit") {
                    transpileSource(source)
                }
            assertContains(thrown.message.orEmpty(), "ktox:", message = "#235: the message must be actionable")
        }
    }

    // ── #244/#251: Kotlin's `field` keyword ──────────────────────────────────────────────────

    @Test
    fun `issue 244 - the field keyword reads and writes the backing field`() {
        // This emitter had NO `field` lowering at all: both accessors emitted a bare `field`. An ES
        // class body is always strict, so that is not the "undeclared global" the issue assumed —
        // it is a hard `ReferenceError: field is not defined` that abandons the rest of the script.
        val js =
            transpileSource(
                """
                class Box {
                    var quantity: Int = 1
                        get() {
                            return field + 1
                        }
                        set(value) {
                            field = value * 2
                        }
                }
                """,
            )
        assertContains(js, "return ((this.quantity + 1) | 0);", message = "#244: the getter reads the field: $js")
        assertContains(js, "this.quantity = Math.imul(value, 2);", message = "#244: the setter writes the field: $js")
        assertFalse(js.contains("field"), "#244: no bare `field` may survive: $js")
        assertFalse(js.contains("this.getQuantity()"), "#244: the getter must not call itself: $js")

        val runnable =
            transpileForNode(
                """
                class Box {
                    var quantity: Int = 1
                        get() {
                            return field + 1
                        }
                        set(value) {
                            field = value * 2
                        }

                    var tally: Int = 0
                        get() {
                            return field
                        }
                        set(value) {
                            field = value
                            field += 1
                            field++
                        }
                }

                fun read(b: Box): Int = b.quantity

                fun write(b: Box, v: Int) {
                    b.quantity = v
                }

                fun readTally(b: Box): Int = b.tally

                fun writeTally(b: Box, v: Int) {
                    b.tally = v
                }
                """,
            )
        // The string match alone would not have caught this: the CURRENT output throws on both legs,
        // so `quantity` never moved at all. `tally` is the write MATRIX — a compound and an increment
        // on the backing field, each of which would recurse into the setter if it routed through it.
        runNode(
            runnable,
            """
            const b = new Box();
            assert.strictEqual(read(b), 2, "the getter adds one to the stored 1");
            write(b, 7);
            assert.strictEqual(read(b), 15, "the setter stored 14, the getter adds one");
            writeTally(b, 5);
            assert.strictEqual(readTally(b), 7, "= then += then ++ all wrote the field");
            """.trimIndent(),
        )
    }

    @Test
    fun `issue 251 - a METHOD named field called from an accessor stays a method call`() {
        // The JS emitter got this shape right by ACCIDENT (no lowering to misfire), and the backing
        // read next to it was broken — the same missing decision seen from the other side.
        val js =
            transpileSource(
                """
                class Weather {
                    fun field(layer: Int): Int {
                        return layer * 2
                    }

                    var strength: Int = 1
                        get() {
                            return field(3) + field
                        }
                }
                """,
            )
        assertContains(js, "return ((this.field(3) + this.strength) | 0);", message = "#251: call, then field: $js")
    }

    @Test
    fun `issue 244 - a field string LITERAL and a lambda PARAMETER named field are not backing reads`() {
        // The two shapes the textual passes corrupted in the other backends. Pinned here too, because
        // the decision is now core's and one lowering answers for every target.
        val js =
            transpileSource(
                """
                class Box {
                    var label: String = ""
                        get() {
                            val prefix = "field"
                            return prefix + field
                        }

                    var count: Int = 0
                        get() {
                            val doubled = listOf(1, 2, 3).map { field -> field * 2 }
                            return field + doubled.size
                        }
                }
                """,
            )
        assertContains(js, """const prefix = "field";""", message = "#244: a string literal is not code: $js")
        assertContains(js, "return prefix + this.label;", message = "#244: the real read still lowers: $js")
        assertContains(js, "[1, 2, 3].map((field) => {", message = "#244: the parameter keeps its name: $js")
        assertContains(js, "return Math.imul(field, 2);", message = "#244: and its uses read the parameter: $js")
        assertContains(js, "return ((this.count + doubled.length) | 0);", message = "#244: the real read still lowers: $js")
    }

    @Test
    fun `issue 252 - a NULLABLE == is null-tolerant, at the operator and through the comparer`() {
        // The open tail of #252. `==` between two NULLABLE operands emitted `===`, so an explicitly
        // null field and a field the wire dropped compared UNEQUAL — and the hole leaks THROUGH the
        // structural comparer, whose null-tolerant legs are never reached because it prefers the
        // class's DECLARED equality, and that `equals` is the code carrying the strict `===`.
        //
        // lua is naturally right (a missing key IS nil), which is why this is JS-only.
        val js =
            transpileSource(
                """
                class Offer(val id: String, val tag: String?, val bonus: Int?) {
                    override fun equals(other: Any?): Boolean {
                        val o = (other as Offer?) ?: return false
                        return id == o.id && tag == o.tag && bonus == o.bonus
                    }
                    override fun hashCode(): Int = id.length
                }

                fun sameTag(a: String?, b: String?): Boolean = a == b
                fun differentTag(a: String?, b: String?): Boolean = a != b
                fun mixed(a: String?, b: String): Boolean = a == b
                fun ids(a: String, b: String): Boolean = a == b
                fun referential(a: String?, b: String?): Boolean = a === b
                fun anyEqual(a: Any?, b: Any?): Boolean = a == b
                fun nullCheck(a: String?): Boolean = a == null
                """,
            )
        val tolerant = "((__a, __b) => __a === __b || (__a == null && __b == null))"
        assertContains(js, "return $tolerant(a, b);", message = "#252: two nullable operands: $js")
        assertContains(js, "return !$tolerant(a, b);", message = "#252: `!=` negates it: $js")
        // The declared equality is where the hole actually bit — the comparer calls straight into it.
        assertContains(js, "$tolerant(this.tag, o.tag)", message = "#252: a nullable FIELD too: $js")
        assertContains(js, "$tolerant(this.bonus, o.bonus)", message = "#252: and a nullable Int: $js")
        // Either operand nullable is the gate, not both: when one side cannot be null the extra leg
        // can never fire, so covering the mixed shape costs nothing and keeps the rule honest.
        val mixedBody = js.substringAfter("function mixed(a, b)").substringBefore("\n}")
        assertContains(mixedBody, tolerant, false, "#252: String? vs String is covered: $js")
        // Two NON-nullable operands keep the strict form, and `===` stays Kotlin's referential
        // identity even on nullable operands — tolerating null there would answer a different question.
        val idsBody = js.substringAfter("function ids(a, b)").substringBefore("\n}")
        assertContains(idsBody, "return a === b;", false, "#252: a non-nullable pair stays strict: $js")
        val referentialBody = js.substringAfter("function referential(a, b)").substringBefore("\n}")
        assertContains(referentialBody, "return a === b;", false, "#252: `===` stays referential: $js")
        // And a LITERAL null operand keeps #51's loose null check rather than growing an IIFE.
        assertContains(js, "return a == null;", message = "#252: `== null` is still a null check: $js")

        val runnable =
            transpileForNode(
                """
                class Offer(val id: String, val tag: String?, val bonus: Int?) {
                    override fun equals(other: Any?): Boolean {
                        val o = (other as Offer?) ?: return false
                        return id == o.id && tag == o.tag && bonus == o.bonus
                    }
                    override fun hashCode(): Int = id.length
                }

                fun sameOffer(a: Offer, b: Offer): Boolean = a == b
                fun sameTag(a: String?, b: String?): Boolean = a == b
                fun differentTag(a: String?, b: String?): Boolean = a != b
                fun anyEqual(a: Any?, b: Any?): Boolean = a == b
                fun nullCheck(a: String?): Boolean = a == null
                """,
            )
        runNode(
            runnable,
            """
            const constructed = new Offer("x", null, null);
            // The wire form of the SAME offer: the fields it has no value for are simply absent.
            const wire = { id: "x" };
            assert.strictEqual(
              Offer.prototype.equals.call(constructed, wire),
              true,
              "the declared equals: an explicit null equals an absent field",
            );
            assert.strictEqual(sameOffer(constructed, wire), true, "and the comparer, which calls into it");
            assert.strictEqual(sameTag(null, undefined), true, "null and undefined are one value here (#51)");
            assert.strictEqual(differentTag(null, undefined), false, "`!=` agrees");
            assert.strictEqual(sameTag("a", "a"), true, "two present values still compare by value");
            assert.strictEqual(sameTag("a", "b"), false, "and unequal ones are unequal");
            assert.strictEqual(sameTag("", null), false, "a present empty string is not absent");
            assert.strictEqual(nullCheck(undefined), true, "#51's null check is untouched");
            // A bare loose `==` would have been the short rendering and it is WRONG: JS coerces across
            // types, Kotlin never does. This assertion is what forbids it.
            assert.strictEqual(anyEqual(0, ""), false, "Kotlin does not coerce 0 to an empty string");
            assert.strictEqual(anyEqual(0, false), false, "nor 0 to false");
            assert.strictEqual(anyEqual(null, undefined), true, "but both-absent is equal");
            """.trimIndent(),
        )
    }
}
