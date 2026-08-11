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
            transpileSource(
                """
                class Unit(val prestige: Int)

                fun lowest(units: List<Unit>): Int = units.minOfOrNull { it.prestige } ?: 0
                """,
            )
        assertFalse(js.contains(".minOfOrNull("), "#198: never a bare Array method: " + js)
        assertContains(js, "Math.min", false, "#198: lowered to a real min over the mapped values: " + js)
    }

    @Test
    fun `issue 198 - a collection function neither Array nor KtoxSequence carries is REJECTED`() {
        // The guard that makes #198 unrepeatable. `runningFoldIndexed` is in core's list, has no
        // JS branch, and is on neither prototype — exactly the shape that shipped.
        assertFailsWith<KtoxUnsupportedException> {
            transpileSource(
                """
                fun sums(xs: List<Int>): List<Int> = xs.runningFoldIndexed(0) { i, acc, x -> acc + x + i }
                """,
            )
        }
    }

    @Test
    fun `issue 198 - a function KtoxSequence DOES carry still falls through`() {
        // The other half of the gate: most collection names deliberately reach plainDotCall,
        // because KtoxSequence names its operations after Array's. Rejecting those would break
        // every sequence chain in the addon.
        val js =
            transpileSource(
                """
                fun firstTwo(xs: List<Int>): List<Int> = xs.asSequence().take(2).toList()
                """,
            )
        assertContains(js, "take(2)", false, "#198: a sequence op keeps its method call: " + js)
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
        assertContains(js, "([index, newOffer, oldOffer]) =>", message = "#246: the 3-ary parameter is a pattern: $js")
        // The controls — the arities that were always right, in the same chain over the same Triple.
        assertContains(js, "([index]) =>", message = "#246: the 1-ary parameter is a pattern: $js")
        assertContains(js, "([_, newOffer]) =>", message = "#246: the 2-ary parameter is a pattern: $js")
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
}
