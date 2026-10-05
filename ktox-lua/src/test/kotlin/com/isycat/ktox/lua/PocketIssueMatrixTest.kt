package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verification matrix for the pocket2 KTOX-ISSUES list (lua side): one test per issue whose
 * fix status needed CONFIRMING before the consumer workaround is unwound. Each test is the
 * minimal repro from the issue write-up.
 */
private const val NL = "\n"

class PocketIssueMatrixTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-issue-matrix").toFile()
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

    private fun transpileTwo(
        first: Pair<String, String>,
        second: Pair<String, String>,
    ): String {
        val f1 = File(tempDir, first.first).apply { writeText(first.second.trimIndent()) }
        val f2 = File(tempDir, second.first).apply { writeText(second.second.trimIndent()) }
        return transpiler.transpile(f2, allSourceFiles = listOf(f1, f2))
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
    fun `issue 71 - a same-named top-level fun cannot satisfy a qualified member call`() {
        // A KV script entry point (top-level fun removeModifierByName) shares its name with an
        // extern MEMBER. A QUALIFIED call `unit.removeModifierByName(x)` must still rename on
        // the receiver's classpath root — a top-level non-extension function is only callable
        // BARE, so accepting it left the member call unrenamed (nil method at runtime).
        val lua = transpileTwo(
            "Globals.kt" to
                """
                class ItemRunScript

                fun removeSelf(params: ItemRunScript) {
                }
                """,
            "Test.kt" to
                """
                interface PocketUnit : BaseNPC

                fun strip(to: PocketUnit, names: List<String>) {
                    names.forEach { t -> to.removeSelf() }
                }
                """,
        )
        assertContains(lua, "to:RemoveSelf()", message = "#71: member call must rename on the extern root:\n$lua")
        assertFalse(
            lua.contains("to:removeSelf"),
            "#71: unrenamed member call (top-level fun hijacked resolution):\n$lua",
        )
    }

    @Test
    fun `issue 74 - explicit this inside a singleton object renders as the object table`() {
        // Object members are DOT-emitted with no self parameter — an explicit `this.member`
        // must render `Object.member`; a literal `self` is a nil global (the shop's unit
        // pool cache crashed on first roll).
        val lua = transpileSource(
            """
            object Cfg {
                var cache: Int? = null

                fun roll(): Int {
                    if (this.cache == null) {
                        this.cache = 5
                    }
                    return this.cache!!
                }
            }
            """,
        )
        assertContains(lua, "Cfg.cache", message = "#74: explicit this must qualify with the object table:\n$lua")
        assertFalse(lua.contains("self.cache"), "#74: literal self inside an object is a nil global:\n$lua")
    }

    @Test
    fun `issue 73 - a same-named top-level class cannot hijack a bare member call`() {
        // Kotlin scoping: inside a class, a bare call resolves to the class's OWN member
        // function before any same-named top-level class constructor. A move ability
        // `class refresh` hijacked PocketShop's `refresh("free")` into a silent ability
        // CONSTRUCTION — the shop never sent an update and every card stayed blank.
        val lua = transpileTwo(
            "Ability.kt" to
                """
                class refresh {
                    fun cast() {
                    }
                }
                """,
            "Test.kt" to
                """
                class Shop {
                    fun prep() {
                        refresh("free")
                    }

                    fun refresh(source: String) {
                    }
                }
                """,
        )
        assertContains(lua, "self:refresh(\"free\")", message = "#73: bare member call must self-qualify:\n$lua")
        assertFalse(
            Regex("""(?<!self:)refresh\("free"\)""").containsMatchIn(lua),
            "#73: member call hijacked into a class construction:\n$lua",
        )
    }

    @Test
    fun `issue 72 - for over indices emits a numeric range, not a property read`() {
        // Kotlin `for (i in list.indices)` — `.indices` is not a lua table field; the raw
        // property read emitted nil and ipairs(nil) crashed. Lower to a numeric 0-based loop.
        val lua = transpileSource(
            """
            fun sum(items: List<Int>): Int {
                var total = 0
                for (i in items.indices) {
                    total += items[i]
                }
                return total
            }
            """,
        )
        assertFalse(lua.contains(".indices"), "#72: .indices survived as a property read:\n$lua")
        assertContains(lua, "for i = 0, #items - 1 do", message = "#72: expected a numeric 0-based loop:\n$lua")
    }

    @Test
    fun `issue 70 - inherited source-base member reads qualify with self`() {
        // A property inherited from a SOURCE base class (ctor-param val AND body var) read
        // from a subclass method must emit `self.<name>` — the bare name is a nil GLOBAL at
        // runtime. This silently broke every status condition (bare `condition`), battle
        // listener deregistration (bare `registration`), and the transform ability (bare
        // `originalTarget`); reads of the subclass's OWN members were always correct.
        val lua = transpileSource(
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
        assertContains(lua, "self.registration ~= nil", message = "#70: inherited body var must read via self:\n$lua")
        assertContains(lua, "return self.condition", message = "#70: inherited ctor-param val must read via self:\n$lua")
        assertFalse(
            Regex("""\bif registration\b""").containsMatchIn(lua),
            "#70: bare global read of an inherited member:\n$lua",
        )
    }

    @Test
    fun `issue 115 - bare read of a CLASSPATH-inherited accessor qualifies with self`() {
        // pocket2 modifier_bench: `class modifier_bench : ModifierLua` reads bare `name`,
        // inherited from the CLASSPATH `Buff` (`@get:NativeName("GetName")`). The source-only
        // supertype walk cannot see a compiled supertype, so the bare read leaked out as a nil
        // Lua GLOBAL — the reason call sites needed an explicit `this.` (`this.name`). The
        // classpath-aware membership gate must qualify it to `self:GetName()`. BuffFixture /
        // ModifierLuaFixture (BaseNPC.kt) are the compiled-classpath modifier shape.
        val lua = transpileSource(
            """
            external fun hasModifier(n: String): Boolean

            class MyModifier : ModifierLuaFixture {
                fun probe(): Boolean {
                    return hasModifier(name)
                }
            }
            """,
        )
        assertContains(
            lua,
            "self:GetName()",
            message = "#115: bare classpath-inherited accessor read must qualify to self:GetName():\n$lua",
        )
        assertFalse(
            Regex("""hasModifier\(name\)""").containsMatchIn(lua),
            "#115: bare nil-global read of the inherited engine accessor leaked:\n$lua",
        )
    }

    @Test
    fun `issue 112 - a custom-getter val read in a ctor-arg property initializer calls the getter`() {
        // pocket2 State.kt: `val a = Consumer(PocketGame.upgradeTemplate)` — a CROSS-FILE object's
        // custom-getter val read as a CONSTRUCTOR ARGUMENT inside a class PROPERTY INITIALIZER must
        // emit the getter call (`Holder.getTemplate()`), not a raw nil field read. The same read in
        // statement position always converted; this guards the initializer/argument path.
        val lua = transpileTwo(
            "Holder.kt" to
                """
                object Holder {
                    private var t: Int = 0
                    val template: Int get() { val e = t; return e }
                }
                """,
            "User.kt" to
                """
                class Consumer(val x: Int)
                class User {
                    val a = Consumer(Holder.template)
                }
                """,
        )
        assertContains(
            lua,
            "Consumer:new(Holder.getTemplate())",
            message = "#112: custom-getter val in a ctor-arg initializer must call the getter:\n$lua",
        )
        assertFalse(
            Regex("""Consumer:new\(Holder\.template\)""").containsMatchIn(lua),
            "#112: raw field read of a custom-getter val leaked in the initializer:\n$lua",
        )
    }

    @Test
    fun `issue 7 - intra-class call to an overridden renamed hook uses the native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            open class Base {
                @NativeName("OnDestroy")
                open fun onDestroy() {
                }
            }

            class Sub : Base() {
                @NativeName("OnDestroy")
                override fun onDestroy() {
                }

                fun shutdown() {
                    onDestroy()
                }
            }
            """,
        )
        assertFalse(lua.contains("self:onDestroy()"), "#7: overridden-hook self-call kept the Kotlin name:\n$lua")
        assertContains(lua, "OnDestroy", message = "#7: hook rename missing entirely:\n$lua")
    }

    @Test
    fun `issue 9 - function overloads do not silently collide`() {
        val lua = try {
            transpileSource(
                """
                object Timers {
                    fun createTimer(cb: () -> Unit) {
                    }

                    fun createTimer(delay: Float, cb: () -> Unit) {
                    }
                }
                """,
            )
        } catch (e: Exception) {
            return // loud rejection is an acceptable fix
        }
        val definitions = Regex("""function Timers[.:](createTimer\w*)\(""").findAll(lua).map { it.groupValues[1] }.toList()
        assertTrue(
            definitions.size == 2 && definitions.toSet().size == 2,
            "#9: each overload owes a definition of its OWN name (second clobbers first otherwise):\n$lua",
        )
    }

    @Test
    fun `issue 10 - safe-cast emits a type guard, not a plain assignment`() {
        val lua = transpileSource(
            """
            fun f(result: Any?): Float? {
                val again = result as? Float
                return again
            }
            """,
        )
        assertFalse(
            Regex("""local again = result\s*$""", RegexOption.MULTILINE).containsMatchIn(lua),
            "#10: `as? Float` dropped the cast entirely:\n$lua",
        )
    }

    @Test
    fun `issue 11 - invoking a function-typed property emits a dot-call`() {
        val lua = transpileSource(
            """
            class H(val cb: (Int) -> Int)

            fun f(h: H): Int = h.cb(5)
            """,
        )
        assertFalse(lua.contains("h:cb(5)"), "#11: colon-call injects the receiver as the lambda's first arg:\n$lua")
    }

    @Test
    fun `issue 14 - super-constructor named arguments are reordered to declaration order`() {
        val lua = transpileSource(
            """
            open class Base(val a: String, val b: Int)

            class Sub : Base(b = 2, a = "x")
            """,
        )
        val superCall = Regex("""Base[^\n]*\(([^\n]*)\)""").findAll(lua)
            .map { it.groupValues[1] }
            .firstOrNull { it.contains("\"x\"") || it.contains("2") }
        assertTrue(
            superCall != null && superCall.indexOf("\"x\"") in 0 until superCall.indexOf("2"),
            "#14: super-ctor args not in declaration order (got: $superCall):\n$lua",
        )
    }

    @Test
    fun `issue 17 - return inside try propagates out of the pcall closure`() {
        val lua = transpileSource(
            """
            fun f(): Int {
                try {
                    return 1
                } catch (e: Exception) {
                }
                return 2
            }
            """,
        )
        // the pcall body's return must be wrapped so the OUTER function returns 1: the body
        // yields `return {1}` and the epilogue unwraps `return __r[1]`
        val body = lua.substringAfter("pcall")
        assertTrue(
            body.contains("return {") && Regex("""return\s+__?\w+\[1\]""").containsMatchIn(body),
            "#17: no return-propagation protocol around the try body:\n$lua",
        )
    }

    @Test
    fun `issue 18 - try-catch in expression position emits valid assigning lua`() {
        val lua = transpileSource(
            """
            fun g(): Boolean = true

            fun f(): Boolean {
                val x = try {
                    g()
                } catch (e: Exception) {
                    false
                }
                return x
            }
            """,
        )
        assertFalse(
            Regex("""^\s*false\s*$""", RegexOption.MULTILINE).containsMatchIn(lua),
            "#18: catch-branch value emitted as a bare statement (invalid lua):\n$lua",
        )
        assertContains(lua, "pcall", message = "#18: no pcall for the try expression:\n$lua")
    }

    @Test
    fun `issue 21 - top-level val calling a later function still initializes correctly`() {
        val lua = transpileSource(
            """
            val X: Int = buildX()

            fun buildX(): Int = 41 + 1
            """,
        )
        val defIdx = lua.indexOf("function buildX")
        val useIdx = lua.indexOf("X = buildX()")
        assertTrue(defIdx in 0 until useIdx, "#21: val initializer runs before the function exists (def=$defIdx use=$useIdx):\n$lua")
    }

    @Test
    fun `issue 22 - return of a postfix increment emits valid lua`() {
        val lua = transpileSource(
            """
            var counter: Int = 0

            fun next(): Int {
                return counter++
            }
            """,
        )
        assertFalse(lua.contains("return counter = "), "#22: postfix inc in return position emitted an assignment:\n$lua")
    }

    @Test
    fun `issue 23 - star-projected is-check does not emit generics verbatim`() {
        val lua = transpileSource(
            """
            fun f(x: Any?): Boolean = x is List<*>
            """,
        )
        assertFalse(lua.contains("List<*>"), "#23: star projection survived into the lua:\n$lua")
    }

    @Test
    fun `issue 24 - statement-bodied if as a lambda tail emits valid lua`() {
        val lua = transpileSource(
            """
            fun f(xs: List<Int>) {
                var a = 0
                var b = 0
                xs.forEach { x ->
                    if (x > 0) {
                        a = x
                    } else {
                        b = x
                    }
                }
            }
            """,
        )
        assertFalse(
            Regex("""and\s+\w+\s*=""").containsMatchIn(lua),
            "#24: statement-bodied if branches collapsed into an and/or chain:\n$lua",
        )
    }

    @Test
    fun `issue 32 - list index through a property chain converts to 1-based`() {
        val lua = transpileSource(
            """
            class Cfg(val types: List<String>)

            fun f(cfg: Cfg): String = cfg.types[0]
            """,
        )
        assertTrue(
            lua.contains("[(0) + 1]") || lua.contains("[0 + 1]") || lua.contains("[1]"),
            "#32: property-chain index emitted raw 0-based access:\n$lua",
        )
    }

    @Test
    fun `issue 33 - consecutive run blocks do not emit adjacent IIFE statements`() {
        val lua = transpileSource(
            """
            fun f() {
                run {
                    val a = 1
                }
                run {
                    val b = 2
                }
            }
            """,
        )
        assertFalse(
            Regex("""end\)\(\)\s*\n\s*\(function""").containsMatchIn(lua),
            "#33: adjacent IIFEs — Lua 5.1 'ambiguous syntax' at load:\n$lua",
        )
    }

    @Test
    fun `issue 34 - one-arg constructor of an imported class is not unwrapped`() {
        val lua = transpileTwo(
            "wrap.kt" to """
                package com.example.a

                class Wrap(val x: Int)
            """,
            "use.kt" to """
                package com.example.b

                import com.example.a.Wrap

                fun f(): Wrap = Wrap(5)
            """,
        )
        assertFalse(
            Regex("""return 5\s*$""", RegexOption.MULTILINE).containsMatchIn(lua),
            "#34: Wrap(5) unwrapped to its bare argument:\n$lua",
        )
        assertContains(lua, "Wrap", message = "#34: no constructor call emitted at all:\n$lua")
    }

    @Test
    fun `issue 36 - inherited-method self-call qualifies the receiver`() {
        val lua = transpileSource(
            """
            open class Base {
                fun register() {
                }
            }

            class Sub : Base() {
                fun go() {
                    register()
                }
            }
            """,
        )
        assertTrue(
            lua.contains("self:register()") || lua.contains("self.register("),
            "#36: inherited self-call emitted as a bare global:\n$lua",
        )
    }

    @Test
    fun `issue 38 - NativeName on a bodied top-level project function renames def and call`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior

            @NativeName("EngineName", TranspileBehavior.NORMAL)
            fun kotlinName(): Int = 1

            fun use(): Int = kotlinName()
            """,
        )
        assertContains(lua, "function EngineName", message = "#38: renamed definition missing:\n$lua")
        assertFalse(lua.contains("kotlinName()"), "#38: call site kept the Kotlin name:\n$lua")
    }

    @Test
    fun `issue 39 - kotlin contracts do not survive as runtime calls`() {
        val lua = transpileSource(
            """
            import kotlin.contracts.ExperimentalContracts
            import kotlin.contracts.contract

            @OptIn(ExperimentalContracts::class)
            fun check(x: Any?): Boolean {
                contract { returns(true) implies (x != null) }
                return x != null
            }
            """,
        )
        assertFalse(lua.contains("contract("), "#39: contract DSL emitted as a runtime call:\n$lua")
    }

    @Test
    fun `issue 47 - map entries consumers work with the emitted representation`() {
        val lua = transpileSource(
            """
            fun f(timers: MutableMap<String, Int>): List<String> {
                return timers.entries.filter { it.value > 1 }.map { it.key }
            }
            """,
        )
        // either the emission destructures via the (k, v) helpers, or the entries records
        // carry .key/.value — a bare positional-pair + .key read mismatch is the bug
        val usesEntriesHelper = lua.contains("ktox_entries")
        val readsProperties = lua.contains(".key") || lua.contains(".value")
        assertFalse(
            usesEntriesHelper && readsProperties && !ktoxLibAttachesEntryFields(),
            "#47: .key/.value reads against positional ktox_entries pairs:\n$lua",
        )
    }

    private fun ktoxLibAttachesEntryFields(): Boolean {
        val lib = checkNotNull(javaClass.classLoader.getResourceAsStream("ktox-lib.lua")) { "ktox-lib.lua" }
            .readBytes().decodeToString()
        // ktox_entries builds its elements through the shared ktox_entryRecord — the one record
        // shape every entry-taking map op now hands its callback — so the named fields are
        // asserted at the builder rather than inlined at each site.
        val fn = lib.substringAfter("function ktox_entries", "").substringBefore("\nend")
        val builder = lib.substringAfter("function ktox_entryRecord", "").substringBefore("\nend")
        return fn.contains("ktox_entryRecord(") && builder.contains("key = ") && builder.contains("value = ")
    }

    @Test
    fun `issue 15 - two catch clauses do not both run`() {
        val lua = transpileSource(
            """
            class AppError(message: String) : Exception(message)

            fun f(): Int {
                var r = 0
                try {
                    r = 1
                } catch (e: AppError) {
                    r = 2
                } catch (e: Exception) {
                    r = 3
                }
                return r
            }
            """,
        )
        // handler bodies must be gated on a type match, not emitted sequentially
        assertTrue(
            lua.contains("ktox_exception_matches") || Regex("""(elseif|else\s+if)""").containsMatchIn(lua),
            "#15: no type discrimination between catch handlers:\n$lua",
        )
    }

    @Test
    fun `issue 12 - private nested class does not clobber a same-named global`() {
        val lua = try {
            transpileTwo(
            "one.kt" to """
                package com.example.one

                object TimersOne {
                    private class Entry(val n: Int)

                    fun make(): Int = Entry(1).n
                }
            """,
            "two.kt" to """
                package com.example.two

                object TimersTwo {
                    private class Entry(val n: Int)

                    fun make(): Int = Entry(2).n
                }
            """,
            )
        } catch (e: Exception) {
            return // loud rejection of the flat-global collision is an acceptable fix
        }
        assertFalse(
            Regex("""^Entry = """, RegexOption.MULTILINE).containsMatchIn(lua),
            "#12: nested private class emitted as the bare global `Entry`:\n$lua",
        )
    }

    @Test
    fun `issue 29 - enum class is visible across files`() {
        val lua = transpileTwo(
            "types.kt" to """
                package com.example.a

                enum class PocketType { NORMAL, GRASS }
            """,
            "use.kt" to """
                package com.example.b

                import com.example.a.PocketType

                fun f(): PocketType = PocketType.GRASS
            """,
        )
        assertFalse(
            Regex("""^local PocketType""", RegexOption.MULTILINE).containsMatchIn(lua),
            "#29: enum emitted file-LOCAL, cross-file reads are nil:\n$lua",
        )
    }

    @Test
    fun `issue 35 - dotted NativeName on a top-level extern renames the call site`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("Timers.CreateTimer")
            external fun createTimer(cb: () -> Unit)

            fun f() {
                createTimer { }
            }
            """,
        )
        assertFalse(
            lua.contains("createTimer("),
            "#35: dotted NativeName call site kept the Kotlin name:\n$lua",
        )
    }

    @Test
    fun `issue 31 - setOf literal has set semantics`() {
        val lua = transpileSource(
            """
            val S: Set<String> = setOf("a", "b", "a")
            """,
        )
        assertTrue(
            lua.contains("ktox_setOf") || lua.contains("addUnique"),
            "#31: setOf emitted a plain array with duplicates:\n$lua",
        )
    }

    @Test
    fun `issue 31 - HashSet constructor does not emit a nil class call`() {
        val lua = transpileSource(
            """
            fun f(): MutableSet<String> = HashSet()
            """,
        )
        assertFalse(
            lua.contains("HashSet:new") || lua.contains("HashSet.new"),
            "#31: HashSet() emitted a call on a nonexistent class:\n$lua",
        )
    }

    @Test
    fun `issue 13 - backtick numeric member emits bracket-quoted`() {
        val lua = transpileSource(
            """
            object Data {
                val `5`: String = "five"
            }
            """,
        )
        assertFalse(
            Regex("""\.5\s*=""").containsMatchIn(lua),
            "#13: backtick member emitted as `.5 =` (syntax error):\n$lua",
        )
    }
    @Test
    fun `issue 37 - bare kotlin math max maps despite an unrelated member named max`() {
        val lua = transpileTwo(
            "cfg.kt" to """
                package com.example.a

                data class Range(val min: Int, val max: Int)
            """,
            "use.kt" to """
                package com.example.b

                import kotlin.math.max

                fun clamp(a: Int, b: Int): Int = max(a, b)
            """,
        )
        assertContains(lua, "ktox_math.max(", message = "#37/#55: unrelated member max poisoned the bare math call:\n$lua")
    }

    @Test
    fun `issue 8 - member rename resolves on an INHERITED property receiver`() {
        val lua = transpileTwo(
            "base.kt" to """
                package com.example.a

                import com.isycat.ktox.annotations.NativeName

                class Unit2 {
                    @NativeName("ForcePlayActivityOnce")
                    fun forcePlayActivityOnce(act: Int) {
                    }
                }

                open class BaseAbility {
                    var originalTarget: Unit2? = null
                }
            """,
            "sub.kt" to """
                package com.example.a

                class LaserAbility : BaseAbility() {
                    fun flinch() {
                        originalTarget!!.forcePlayActivityOnce(1)
                    }
                }
            """,
        )
        assertContains(lua, "ForcePlayActivityOnce(", message = "#8: rename failed on the inherited-property receiver:\n$lua")
    }
    @Test
    fun `issue 48 lua - implicit-this read of a custom-getter property is coherent`() {
        val lua = transpileSource(
            """
            class Shop(val n: Int) {
                fun send() {
                }
            }

            class Board(val shop: Shop)

            class Player(val board: Board) {
                val shop: Shop get() = board.shop

                fun update() {
                    shop.send()
                }

                fun state(): Int = shop.n + 1
            }
            """,
        )
        val plainRead = Regex("""self\.shop[:.]""").containsMatchIn(lua)
        val getterDefined = lua.contains("getShop") || lua.contains("get_shop")
        assertFalse(
            plainRead && getterDefined,
            "#48(lua): read emits a plain nil field while the getter emits a function:\n$lua",
        )
    }

    @Test
    fun `issue 57 - classpath extern accessors on a typed receiver emit engine calls`() {
        // pocket2 live-game shape: `unit` is typed as a CLASSPATH extern (BaseNPC on the test
        // classpath, @get:NativeName accessors), and NO source file declares the accessed names.
        // Reads must emit engine method CALLS, writes must resolve the SETTER name — a classpath
        // MOCK declaration must never pass the "plain source property" tests (its annotations
        // live in the compiled class, so its PSI is unannotated).
        val lua = transpileSource(
            """
            external fun getHero(): BaseNPC

            fun main() {
                val unit = getHero()
                if (unit.isAlive) {
                    unit.health = 0
                }
            }
            """,
        )
        assertContains(lua, "unit:IsAlive()", message = "#57: extern getter read must emit an engine call:\n$lua")
        assertContains(lua, "unit:SetHealth(0)", message = "#57: extern setter write must resolve the SETTER name:\n$lua")
        assertFalse(
            lua.contains("unit.IsAlive") || lua.contains("unit.GetHealth"),
            "#57: extern accessor emitted as a field access:\n$lua",
        )
    }

    @Test
    fun `issue 57 - unrelated plain source property does not hijack a typed extern accessor`() {
        // pocket2 `ability.level = 1` shape: pocket source declares plain `level` ctor vals on
        // unrelated classes; the receiver's type is the classpath extern. The unrelated source
        // property must not force a plain field write.
        val lua = transpileTwo(
            "Bench.kt" to
                """
                data class BenchRow(val health: Int, val isAlive: Boolean)
                """,
            "Test.kt" to
                """
                external fun getHero(): BaseNPC

                fun main() {
                    val unit = getHero()
                    unit.health = 1
                }
                """,
        )
        assertContains(
            lua,
            "unit:SetHealth(1)",
            message = "#57: unrelated plain source property hijacked the typed extern setter:\n$lua",
        )
    }

    @Test
    fun `issue 57 - contract-narrowed source interface resolves inherited engine accessors`() {
        // The full pocket2 GameMode shape: a CBaseEntity-ish handle narrowed by a CONTRACT
        // helper to a SOURCE interface that refines a CLASSPATH extern; the accessed member
        // lives on the classpath supertype, and an unrelated source class declares a plain
        // property with the same name. Only the K1 oracle can see the narrowing, and the
        // member must resolve on the classpath supertype ROOT — never the unrelated source
        // property, never a plain field write.
        val lua = transpileTwo(
            "Bench.kt" to
                """
                data class BenchRow(val health: Int)
                """,
            "Test.kt" to
                """
                import kotlin.contracts.ExperimentalContracts
                import kotlin.contracts.contract

                interface PocketNPC : BaseNPC

                external fun getHero(): BaseNPC?

                @OptIn(ExperimentalContracts::class)
                fun isPocket(e: Any?): Boolean {
                    contract { returns(true) implies (e is PocketNPC) }
                    return e != null
                }

                fun main() {
                    val unit = getHero()
                    if (!isPocket(unit)) {
                        return
                    }
                    if (unit.isAlive) {
                        unit.health = 1
                    }
                }
                """,
        )
        assertContains(
            lua,
            "unit:SetHealth(1)",
            message = "#57: inherited engine setter must resolve through the source interface:\n$lua",
        )
        assertContains(
            lua,
            "unit:IsAlive()",
            message = "#57: inherited engine getter must resolve through the source interface:\n$lua",
        )
    }

    @Test
    fun `issue 57 - contract-narrowed source interface resolves inherited engine METHOD renames`() {
        // The method-call face of the accessor case above: `unit.removeSelf()` where `unit` is
        // contract-narrowed to a SOURCE interface refining the classpath extern, and the method's
        // @NativeName lives on the classpath supertype. The call rename must resolve through the
        // narrowed type's classpath supertype root (`unit:RemoveSelf()`), never emit unrenamed.
        val lua = transpileSource(
            """
            import kotlin.contracts.ExperimentalContracts
            import kotlin.contracts.contract

            interface PocketNPC : BaseNPC

            external fun getHero(): BaseNPC?

            @OptIn(ExperimentalContracts::class)
            fun isPocket(e: Any?): Boolean {
                contract { returns(true) implies (e is PocketNPC) }
                return e != null
            }

            fun main() {
                val unit = getHero()
                if (!isPocket(unit)) {
                    return
                }
                unit.removeSelf()
            }
            """,
        )
        assertContains(
            lua,
            "unit:RemoveSelf()",
            message = "#57(methods): inherited engine method rename must resolve through the source interface:\n$lua",
        )
    }

    @Test
    fun `issue 58 - bare companion function calls qualify with the class table`() {
        // pocket2 BoardLocations shape: an instance method and a companion function both call
        // sibling companion functions BARE. Companion functions are emitted on the class table
        // (`Board.fn`), so an unqualified emission is a nil global at runtime.
        val lua = transpileSource(
            """
            class Board(val id: Int) {
                fun findWithin(name: String): Int = consensusMatch(name, id)

                companion object {
                    private fun near(a: Int, b: Int): Boolean = a == b

                    private fun consensusMatch(name: String, root: Int): Int {
                        if (near(root, 0)) {
                            return 0
                        }
                        return name.length + allRoots()
                    }

                    private fun allRoots(): Int = 3
                }
            }
            """,
        )
        assertContains(lua, "Board.consensusMatch(name, self.id)", message = "#58: instance→companion call unqualified:\n$lua")
        assertContains(lua, "Board.near(root, 0)", message = "#58: companion→companion call unqualified:\n$lua")
        assertContains(lua, "Board.allRoots()", message = "#58: companion→companion call unqualified:\n$lua")
    }

    @Test
    fun `issue 58 - locals and instance members still win over a same-named companion function`() {
        // The companion's `ping` takes a parameter: an instance member and a companion member of
        // ONE signature share one slot on the class table, and that pair is refused loudly.
        val lua = transpileSource(
            """
            class Board(val id: Int) {
                fun ping(): Int = 1

                fun viaMember(): Int = ping()

                fun viaLocal(): Int {
                    fun near(a: Int): Int = a
                    return near(2)
                }

                companion object {
                    fun ping(tag: String): Int = 0

                    fun near(a: Int): Int = 0
                }
            }
            """,
        )
        assertContains(lua, "self:ping()", message = "#58: own instance member must win over the companion:\n$lua")
        assertFalse(
            lua.contains("Board.near(2)"),
            "#58: local fun must shadow the companion member:\n$lua",
        )
    }

    @Test
    fun `issue 59 - uninitialized class val assigned in init emits no dead stub accessor`() {
        val lua = transpileSource(
            """
            class Spot(val id: Int) {
                val target: Int
                var label: String

                init {
                    target = id + 1
                    label = "spot"
                }
            }
            """,
        )
        assertFalse(
            lua.contains("function Spot:getTarget() end") || lua.contains("function Spot:setLabel"),
            "#59: plain init-assigned property emitted a dead stub accessor:\n$lua",
        )
        assertContains(lua, "self.target = ktox_wrap32(self.id + 1)", message = "#59: init assignment must be a plain field write:\n$lua")
    }

    @Test
    fun `issue 60 - elvis with a side-effecting RHS evaluates lazily`() {
        // `x ?: error("missing")` — lua evaluates call arguments EAGERLY, so plain
        // `ktox_elvis(x, error(...))` threw ALWAYS, even when x was present (pocket2:
        // every BoardLocations construction died on a fail-fast that should never fire).
        val lua = transpileSource(
            """
            external fun probe(): String?

            fun need(): String = probe() ?: error("missing probe")

            fun pick(fallback: () -> String): String = probe() ?: fallback()

            fun cheap(v: String?): String = v ?: "default"
            """,
        )
        assertContains(lua, "ktox_elvis_lazy", message = "#60: side-effecting elvis RHS must be a thunk:\n$lua")
        assertFalse(
            Regex("""ktox_elvis\([^\n]*error\(""").containsMatchIn(lua),
            "#60: error() passed as an EAGER ktox_elvis argument:\n$lua",
        )
        assertContains(lua, "ktox_elvis(v, \"default\")", message = "#60: pure RHS keeps the cheap eager form:\n$lua")
    }

    @Test
    fun `issue 61 - locals named like imported stdlib functions are not hijacked`() {
        // pocket2 BoardLocations shape: `import kotlin.math.min` + a LOCAL named `min` holding
        // an object. Name-reference mapping sent every bare `min` to ktox_math.min — so `min.x`
        // emitted `ktox_math.min.x` ("attempt to index field 'min' (a function value)"). A bare
        // reference to an imported stdlib FUNCTION is not valid Kotlin (that needs `::`), so
        // only CONSTANTS (PI, E) may map in value position; function mappings stay call-only.
        val lua = transpileSource(
            """
            import kotlin.math.PI
            import kotlin.math.max
            import kotlin.math.min

            class V(val x: Int)

            class B(val lo: V, val hi: V)

            fun mid(b: B): Double {
                val max = b.hi
                val min = b.lo
                return (min.x + max.x) / 2 + min(min.x, max.x) + max(1, 2) + PI
            }
            """,
        )
        assertFalse(
            lua.contains("ktox_math.min.x") || lua.contains("ktox_math.max.x"),
            "#61: local named like an imported stdlib function was hijacked:\n$lua",
        )
        assertContains(lua, "ktox_math.min(min.x, max.x)", message = "#61: the CALL must still map:\n$lua")
        assertContains(lua, "ktox_math.max(1, 2)", message = "#61: the CALL must still map:\n$lua")
        // (A constant in value position is its value: core writes kotlin.math's PI as the double it is.)
        assertContains(lua, "3.141592653589793", message = "#61: constants stay mapped in value position:\n$lua")
    }

    @Test
    fun `issue 64 - string indexing emits sub, never table indexing`() {
        // Lua strings are not indexable tables — `s[i]` on a string is silently nil. pocket2's
        // generateId built "nil"x16 from CHARSET[randomInt(...)], so EVERY timer shared one
        // name and each CreateTimer clobbered the previous: the whole game's timing collapsed.
        val lua = transpileSource(
            """
            private const val CHARSET = "ABC123"

            fun generateId(length: Int): String {
                var id = ""
                for (i in 0 until length) {
                    id += CHARSET[i % CHARSET.length]
                }
                return id
            }

            fun firstChar(s: String): Char = s[0]
            """,
        )
        assertContains(
            lua,
            "ktox_charAt(CHARSET, ktox_irem(i, #(CHARSET)))",
            message = "#64: string index must emit the char helper:\n$lua",
        )
        assertContains(lua, "ktox_charAt(s, 0)", message = "#64: param string index must emit the char helper:\n$lua")
        assertFalse(
            Regex("""CHARSET\[""").containsMatchIn(lua),
            "#64: string emitted as an indexed table:\n$lua",
        )
    }

    @Test
    fun `issue 49 - unattributable receiver does not borrow an unrelated source custom getter`() {
        val lua = transpileSource(
            """
            class PlayerFrame {
                val order: Float get() = 1f
            }

            class GraphNode(val tier: Int, val order: Int)

            fun f(a: Any?, b: Any?): Int {
                @Suppress("UNCHECKED_CAST")
                val x = a as GraphNode
                @Suppress("UNCHECKED_CAST")
                val y = b as GraphNode
                return x.order - y.order
            }
            """,
        )
        assertFalse(
            lua.contains("x:getOrder") || lua.contains("x.getOrder"),
            "#49: plain data read borrowed an unrelated class's custom getter:\n$lua",
        )
    }

    @Test
    fun `issue 84 - self-shadowing local initializer reads the outer binding, not the new local`() {
        // pocket2 modifier gate shape: `val parent = parent.valid ?: return` — the RHS `parent`
        // is the MEMBER accessor (the local is not yet in scope inside its own initializer),
        // but the shadow walkers matched the being-declared local and emitted a bare
        // `parent.valid` — an untyped nil read.
        val lua = transpileSource(
            """
            class ValidGateHolder(private val unit: BaseNPC) {
                fun grab(): BaseNPC? {
                    val unit = unit.valid ?: return null
                    return unit
                }
            }

            val BaseNPC.valid: BaseNPC?
                get() = if (this.isAlive) this else null
            """,
        )
        assertContains(
            lua,
            "local unit = self.unit:valid()",
            message = "#84: the initializer must read the member and resolve the extension:\n$lua",
        )
    }

    @Test
    fun `issue 84 - self-shadowing initializer converts a classpath ACCESSOR receiver`() {
        // The modifier-gate face: the outer binding is an INHERITED CLASSPATH accessor
        // (ModifierLua.parent → GetParent), so the RHS must emit `self:GetParent():valid()` —
        // a bare `parent:valid()` reads a nil global.
        val lua = transpileSource(
            """
            class GateMod : ModifierFixture {
                fun onCreated() {
                    val parent = parent.valid() ?: return
                    parent.removeSelf()
                }
            }

            fun BaseNPC.valid(): BaseNPC? = if (this.isAlive) this else null
            """,
        )
        assertContains(
            lua,
            "local parent = self:GetParent():valid()",
            message = "#84(accessor): the shadowing initializer must read the accessor via self:\n$lua",
        )
    }

    @Test
    fun `issue 86 - extensions on native receivers avoid the class table entirely`() {
        // Host class tables may not exist as globals AT ALL (dota entity classes never do) —
        // an unguarded install crashed foreign VMs, a guarded one silently skipped, and a
        // deferred one left the method nil until the host defined the global (never, for
        // engine classes). Extension PROPERTIES and FUNCTIONS both emit the FREE face (#95
        // finished the function side).
        val lua = transpileSource(
            """
            val RenamedNPC.tag: String
                get() = this.unitName

            fun RenamedNPC.poke() {
                removeSelf()
            }

            fun use(u: RenamedNPC) {
                u.poke()
            }
            """,
        )
        assertContains(
            lua,
            "function CFixtureNPC_tag(self)",
            message = "#86: native-receiver extension property must be a FREE getter:\n$lua",
        )
        assertContains(
            lua,
            "function CFixtureNPC_poke(self)",
            message = "#86/#95: native-receiver extension function must be a FREE function:\n$lua",
        )
        assertContains(
            lua,
            "CFixtureNPC_poke(u)",
            message = "#86/#95: the call site must route to the free function:\n$lua",
        )
        assertFalse(
            lua.contains("function CFixtureNPC:") || lua.contains("u:poke"),
            "#86/#95: nothing may land on or dispatch via the host class table:\n$lua",
        )
    }

    @Test
    fun `issue 95 - identically-named native receiver still classifies as table-less`() {
        // pocket2 PocketUnit.kt: `fun CBaseEntity?.isPocketUnit()` — CBaseEntity's @NativeName
        // EQUALS its source name, so the old `native != originalBase` classifier saw a plain
        // Kotlin receiver and emitted `function CBaseEntity:isPocketUnit()`, indexing a nil
        // global AT LOAD — which killed the whole require graph (battle modifiers, generic.lua,
        // the client VM entry). Nullable receivers are the common shape for validity helpers.
        val lua = transpileSource(
            """
            fun SameNameNPC?.gone(): Boolean {
                return this == null
            }

            fun use(u: SameNameNPC?): Boolean = u.gone()
            """,
        )
        assertContains(
            lua,
            "function SameNameNPC_gone(self)",
            message = "#95: same-named native receiver must emit the FREE face:\n$lua",
        )
        assertContains(
            lua,
            "SameNameNPC_gone(u)",
            message = "#95: the call site must route to the free function:\n$lua",
        )
        assertFalse(
            lua.contains("function SameNameNPC:"),
            "#95: a colon install indexes a nil global at load:\n$lua",
        )
    }

    @Test
    fun `issue 95 - a member FIELD shadows a same-named extension at its own call site`() {
        // pocket2 GameMode: `event.entity.entity` — the request class's FIELD `entity`
        // (typed EntityIndex) and the extension `val EntityIndex.entity` share a simple
        // name; the name-keyed routing map rewrote the FIELD read too, emitting
        // `EntityIndex_entity(EntityIndex_entity(event))` (EntIndexToHScript fed the wire
        // TABLE). A receiver whose own type declares the name keeps member access.
        val lua = transpileTwo(
            "Lib.kt" to
                """
                @JvmInline
                value class FixtureIdx(val v: Int)

                val FixtureIdx.entity: Int
                    get() = this.v * 2
                """,
            "Test.kt" to
                """
                class PositionRequest(val entity: FixtureIdx)

                fun use(r: PositionRequest): Int {
                    return r.entity.entity
                }
                """,
        )
        assertContains(
            lua,
            "FixtureIdx_entity(r.entity)",
            message = "#95(shadow): the FIELD read stays a field; only the OUTER read routes:\n$lua",
        )
        assertFalse(
            lua.contains("FixtureIdx_entity(FixtureIdx_entity(r))") || lua.contains("FixtureIdx_entity(r)"),
            "#95(shadow): the member field was hijacked by the same-named extension:\n$lua",
        )
    }

    @Test
    fun `issue 109 - a source enum entry with a wire NativeName stays a table access`() {
        // `EventLogEventType.BREAK_STREAK` (source enum, entries carry their WIRE string
        // as @NativeName) emitted a bare `breakStreak` identifier in BOTH targets: an
        // undefined ReferenceError in js, a silent nil on the lua wire. The
        // native-constant path applies only to @NativeName-annotated enum TYPES.
        val lua = transpileSource(
            """
            enum class LogKind {
                @NativeName("breakStreak")
                BREAK_STREAK,
                @NativeName("taunt")
                TAUNT,
            }

            fun send(kind: LogKind) {}

            fun go() {
                send(LogKind.BREAK_STREAK)
            }
            """,
        )
        assertContains(lua, "send(LogKind.BREAK_STREAK)", message = "#109 table access kept:" + NL + lua)
        assertFalse(
            Regex("""send\(breakStreak\)""").containsMatchIn(lua),
            "#109: the wire value leaked as a bare global:" + NL + lua,
        )
    }

    @Test
    fun `issue 111 - a NativeName top-level fun never renames a same-named object member call`() {
        // pocket2 addon_game_mode: `@NativeName("Activate") fun activate()` (the engine
        // hook) made the unrelated `GameMode.activate()` MEMBER call emit
        // `GameMode.Activate()` - nil at runtime. Receiver members win over same-named
        // top-level functions.
        val lua = transpileTwo(
            "GameMode.kt" to
                """
                package com.example

                object GameMode {
                    var activated: Boolean = false

                    fun activate() {
                        activated = true
                    }
                }
                """,
            "addon_game_mode.kt" to
                """
                package com.example

                @NativeName("Warm")
                fun warm() {
                }

                @NativeName("Activate")
                fun activate() {
                    GameMode.activate()
                }

                fun main() {
                    if (GameMode.activated) {
                        println("again")
                    }
                }
                """,
        )
        assertContains(lua, "GameMode.activate()", message = "#111 member call kept its source name:" + NL + lua)
        assertFalse(
            Regex("""GameMode[.:]Activate\(""").containsMatchIn(lua),
            "#111: the top-level rename hijacked the member call:" + NL + lua,
        )
    }

    @Test
    fun `kotlin random maps to ktox_random in lua (shared-source parity with js)`() {
        // ONE shared IdGenerator (pocket2 :shared) uses kotlin.random.Random in both
        // targets; the lua side rides ktox_random.
        val lua = transpileSource(
            """
            import kotlin.random.Random

            private const val CHARSET = "abc123"

            fun generateId(length: Int): String {
                var id = ""
                repeat(length) {
                    id += CHARSET[Random.nextInt(CHARSET.length)]
                }
                return id
            }
            """,
        )
        assertContains(lua, "ktox_random.nextInt(", message = "Random maps to ktox_random:" + NL + lua)
        assertContains(lua, "ktox_charAt(CHARSET, ktox_random.nextInt(", message = "single-eval char pick:" + NL + lua)
    }

    @Test
    fun `issue 110 - a side-effecting string index evaluates exactly once`() {
        // pocket2 generateId: `ID_CHARSET[randomInt(...)]` inlined the index expression
        // into BOTH string.sub bounds, re-running the random draw - ids came out as
        // multi-char alphabet runs (or empty). Char indexing must evaluate its index once.
        val lua = transpileSource(
            """
            fun pick(charset: String, roll: () -> Int): Char {
                return charset[roll()]
            }
            """,
        )
        assertContains(lua, "ktox_charAt(charset, ", message = "#110 single-eval char index:" + NL + lua)
        assertFalse(
            Regex("""string\.sub\([^)]*roll[^)]*roll""").containsMatchIn(lua),
            "#110: the index expression is duplicated into both sub() bounds:" + NL + lua,
        )
    }

    @Test
    fun `issue 107 - a singleton object member shadows a same-named value-class extension`() {
        // pocket2 UI.error(playerId, msg) vs `fun PlayerID.error(msg)`: the extension
        // free-face hijacked the OBJECT member call, emitting
        // `PlayerID_error(UI, playerId, errorMessage)` - the UI TABLE landed in the
        // receiver slot and GetPlayer got an hscript. A static receiver's own members
        // must shadow same-named extensions.
        val lua = transpileSource(
            """
            @JvmInline
            value class Wire(val value: Int)

            fun Wire.report(message: String) = Console.report(this, message)

            object Console {
                fun report(id: Wire, message: String) {
                    println(message)
                }
            }

            fun run(id: Wire) {
                Console.report(id, "hello")
            }
            """,
        )
        assertContains(lua, "Console.report(id, \"hello\")", message = "#107 member call kept:" + NL + lua)
        assertFalse(
            lua.contains("Wire_report(Console"),
            "#107: the extension hijacked the object member call:" + NL + lua,
        )
    }

    @Test
    fun `issue 106 - a local named self is renamed away from the lua receiver`() {
        // pocket2 GenericAbilityExecution: `val self = effect.self; processEffect(self, ...)`
        // emitted `local self = effect.self; self:processEffect(self, ...)` - the local
        // SHADOWED the method receiver and the intra-class call dispatched on the effect
        // table (nil method in-engine). Kotlin has no implicit `self`, so locals/params
        // named `self` rename to `self_` (members named `self` keep their name).
        val lua = transpileSource(
            """
            class Payload(val self: String?)
            class Runner {
                fun go(payload: Payload) {
                    val self = payload.self
                    if (self != null) {
                        use(self)
                    }
                }
                fun use(s: String) {
                    println(s)
                }
            }
            """,
        )
        assertContains(lua, "local self_ = payload.self", message = "#106 declaration:" + NL + lua)
        assertContains(lua, "self:use(self_)", message = "#106 intra-class call keeps the receiver:" + NL + lua)
        assertFalse(
            // The instance local `local self = setmetatable(...)` is the receiver itself;
            // any OTHER `local self =` is a user binding shadowing it.
            Regex("""local self = (?!setmetatable)""").containsMatchIn(lua),
            "#106: a local named self shadows the lua receiver:" + NL + lua,
        )
    }

    @Test
    fun `issue 139 - bare member CALLS inside apply target the scope receiver`() {
        // pocket2 Common.addDamageClassBadge: `label(...).apply { addClass("x") }` emitted a
        // BARE GLOBAL call (nil at runtime) — and inside class members the enclosing class's
        // rewrite claimed it instead of the scope receiver. The CALL half of #104.
        val lua = transpileSource(
            """
            fun clean(m: ModifierFixture) {
                m.parent.apply {
                    removeSelf()
                }
            }
            """,
        )
        assertContains(
            lua,
            "self:RemoveSelf()",
            message = "#139: the bare call must route through the receiver's renamed member:" + NL + lua,
        )
        assertFalse(
            Regex("""^\s*removeSelf\(""", RegexOption.MULTILINE).containsMatchIn(lua),
            "#139: a bare call resolves a GLOBAL, nil at runtime:" + NL + lua,
        )
    }

    @Test
    fun `issue 104 - bare member accesses inside apply target the scope receiver`() {
        // pocket2 GameMode: `unit.addAbility(name).apply { abilityIndex = slot - 1; level = 1 }`
        // emitted BARE GLOBAL writes (`abilityIndex = slot - 1` on _G) - implicit-this member
        // accesses inside a receiver-binding scope lambda must resolve against the SCOPE
        // receiver's type: writes through the @NativeName setter, reads through the getter.
        val lua = transpileSource(
            """
            fun tune(m: ModifierFixture) {
                m.parent.apply {
                    health = 7
                    health = health + 1
                }
            }
            """,
        )
        assertContains(
            lua,
            "self:SetHealth(7)",
            message = "#104: the bare write must route through the receiver's renamed setter:" + NL + lua,
        )
        assertContains(
            lua,
            "self:GetHealth()",
            message = "#104: the bare read must route through the receiver's renamed getter:" + NL + lua,
        )
        assertFalse(
            Regex("""^\s*health\s*=""", RegexOption.MULTILINE).containsMatchIn(lua),
            "#104: a bare assignment writes a GLOBAL, silently:" + NL + lua,
        )
    }

    @Test
    fun `issue 102 - bound callable references rename their native member`() {
        // pocket2 GameMode: `ABILITIES.filter(unit::hasAbility).forEach(unit::removeAbility)` -
        // the reference expands to `function(...) return unit:hasAbility(...) end` in Lua, so an
        // unrenamed native member there is a nil method in-engine, exactly like an unrenamed
        // direct call. Lowering must rewrite the reference name receiver-scoped.
        val lua = transpileSource(
            """
            fun strip(u: RenamedNPC, names: List<String>) {
                names.forEach(u::removeSelf)
            }
            """,
        )
        assertContains(
            lua,
            "u:RemoveSelf(...)",
            message = "#102: a bound reference must carry the member's @NativeName:\n$lua",
        )
        assertFalse(
            lua.contains("u:removeSelf"),
            "#102: the un-renamed member is a nil method in-engine:\n$lua",
        )
    }

    @Test
    fun `issue 98 - RANGE receivers route collection helpers like lists`() {
        // pocket2 killed its hand-rolled range()/shuffle() utils in favor of stdlib idioms:
        // `(1..7).shuffled().forEach { }` and `(0 until n).filter { }`. Expression-position
        // ranges emit plain integer arrays (ktox_range/ktox_rangeUntil), so collection
        // helpers must route on them exactly like on lists — a colon `:shuffled()` on a
        // plain array is a nil method at runtime.
        val lua = transpileSource(
            """
            fun pick(n: Int): List<Int> {
                (1..7).shuffled().forEach { i -> println(i) }
                return (0 until n).filter { it > 2 }
            }
            """,
        )
        assertContains(lua, "ktox_shuffled((ktox_range(1, 7)))", message = "#98: shuffled must route on a range:\n$lua")
        assertContains(lua, "ktox_filter((ktox_rangeUntil(0, n))", message = "#98: filter must route on a range:\n$lua")
        assertFalse(
            lua.contains(":shuffled") || lua.contains(":filter") || lua.contains(":forEach"),
            "#98: colon dispatch on a plain array is nil at runtime:\n$lua",
        )
    }

    @Test
    fun `issue 100 - jar-face native-receiver extension functions route free, KClass overloads gate on class literals`() {
        // ktox-dota-lib ships KClass overloads of the native modifier APIs
        // (`hasModifier(MyModifier::class)`) — same NAME as the native string member. The
        // jar face must (a) route plain jar extensions on native receivers to their free
        // form, and (b) route a member-colliding name ONLY when the call passes a ::class
        // literal — hijacking the STRING call would read `.simpleName` off a plain string.
        val lua = transpileSource(
            """
            import fixture.lib.markPocket
            import fixture.lib.pokeLib
            import fixture.lib.removeSelf

            class marker_thing

            fun use(u: SameNameNPC) {
                u.pokeLib()
                u.removeSelf(marker_thing::class)
                u.removeSelf()
                u.markPocket(marker_thing::class)
                u.markPocket("by_name")
            }
            """,
        )
        assertContains(lua, "SameNameNPC_pokeLib(u)", message = "#100: jar extension must route free:\n$lua")
        assertContains(
            lua,
            "SameNameNPC_removeSelf(u, marker_thing)",
            message = "#100: the ::class call routes to the KClass overload:\n$lua",
        )
        assertContains(
            lua,
            "SameNameNPC_markPocket(u, marker_thing)",
            message = "#100: the ::class call routes to the KClass overload (same-arity pair):\n$lua",
        )
        // The no-::class calls keep NATIVE member dispatch WITH the member's rename — the
        // imported KClass overload must not claim the callee (pocket2:
        // `unit.findModifierByName("x")` emitted un-renamed lowercase once the KClass
        // overload was imported, a nil method in-engine).
        assertContains(
            lua,
            "u:RemoveSelf()",
            message = "#100: the no-arg call keeps the RENAMED native member:\n$lua",
        )
        assertContains(
            lua,
            "u:MarkPocket(\"by_name\")",
            message = "#100: the string call keeps the RENAMED native member:\n$lua",
        )
    }

    @Test
    fun `issue 126 - KClass-TYPED arguments route to the KClass overload like class literals`() {
        // pocket2: `statusModifierClass(code)` returns KClass<out BaseCondition>, and call
        // sites pass the RESULT (or a KClass-typed local/param) instead of a literal. kotlinc
        // resolved those calls to the lib overload (the native binding takes String — it could
        // never apply), but the #100 gate only recognized the SYNTACTIC `::class` literal and
        // re-routed them to the native member: `unit:HasModifier(classTable)` fed a class
        // TABLE into the engine API. The gate must accept any argument whose RESOLVED type is
        // kotlin.reflect.KClass.
        val lua = transpileSource(
            """
            import fixture.lib.markPocket
            import kotlin.reflect.KClass

            class marker_thing

            fun pick(other: Boolean): KClass<marker_thing> = marker_thing::class

            fun use(u: SameNameNPC, cls: KClass<out Any>) {
                u.markPocket(cls)
                val chosen = pick(true)
                u.markPocket(chosen)
                u.markPocket(pick(false))
                u.markPocket("by_name")
            }
            """,
        )
        assertContains(
            lua,
            "SameNameNPC_markPocket(u, cls)",
            message = "#126: a KClass-typed PARAM routes to the KClass overload:\n$lua",
        )
        assertContains(
            lua,
            "SameNameNPC_markPocket(u, chosen)",
            message = "#126: a KClass-typed LOCAL routes to the KClass overload:\n$lua",
        )
        assertContains(
            lua,
            "SameNameNPC_markPocket(u, pick(false))",
            message = "#126: a KClass-returning CALL RESULT routes to the KClass overload:\n$lua",
        )
        assertContains(
            lua,
            "u:MarkPocket(\"by_name\")",
            message = "#126: the string call still keeps the RENAMED native member:\n$lua",
        )
    }

    @Test
    fun `issue 126 - SOURCE-subtype receivers route the KClass overload despite a colliding KV global`() {
        // The second #126 face: pocket declares TOP-LEVEL KV RunScript entry points named
        // like the modifier APIs (GlobalFunctions.kt `fun removeModifierByName(params)`).
        // The #71 guard rightly rejects those for a QUALIFIED call, which drops resolution
        // into the imported-jar-extension attempt — and THAT attempt forName'd the receiver
        // type directly, so a SOURCE subtype receiver (PocketUnit : BaseNPCCreature) could
        // never load and every such site fell back to the native member rename:
        // `caster:RemoveModifierByName(modifier_multiturn)` fed a class TABLE to the engine.
        // The receiver must ground to its CLASSPATH supertype root for the jar-face match.
        val lua = transpileTwo(
            "Globals.kt" to
                """
                class ItemRunScript

                fun markPocket(params: ItemRunScript) {
                }
                """,
            "Test.kt" to
                """
                import fixture.lib.markPocket

                class marker_thing

                interface PU : SameNameNPCPlus

                class Holder(val caster: PU) {
                    fun go() {
                        val c = caster
                        c.markPocket(marker_thing::class)
                    }
                }

                fun direct(u: PU) {
                    u.markPocket(marker_thing::class)
                }
                """,
        )
        assertContains(
            lua,
            "SameNameNPC_markPocket(c, marker_thing)",
            message = "#126: a property-local SOURCE-subtype receiver routes to the KClass overload:\n$lua",
        )
        assertContains(
            lua,
            "SameNameNPC_markPocket(u, marker_thing)",
            message = "#126: a param SOURCE-subtype receiver routes to the KClass overload:\n$lua",
        )
    }

    @Test
    fun `issue 101 - a same-package OBJECT reference emits its require`() {
        // pocket2 addon_game_mode: `GameMode.activate()` — GameMode is same-package (no
        // import), and the entry emitted NO ktox_require("GameMode"), so the engine hit
        // `attempt to index global 'GameMode' (a nil value)` at load. (It was masked for
        // months by 22 modifier imports whose files transitively loaded it.)
        val f1 =
            File(tempDir, "Mode.kt").apply {
                writeText(
                    """
                    package com.example

                    object ModeThing {
                        fun activate() {
                            println("on")
                        }
                    }
                    """.trimIndent(),
                )
            }
        val f2 =
            File(tempDir, "Entry.kt").apply {
                writeText(
                    """
                    package com.example

                    fun Activate() {
                        ModeThing.activate()
                    }
                    """.trimIndent(),
                )
            }
        // The real build always passes the project symbol index (the same-package require
        // face routes through it) — mirror that.
        val index = transpiler.buildSymbolIndex(listOf(f1, f2), listOf(tempDir))
        val lua = transpiler.transpile(f2, symbolIndex = index, allSourceFiles = listOf(f1, f2))
        assertContains(
            lua,
            "ktox_require(\"Mode\")",
            message = "#101: the same-package object reference must emit its require:\n$lua",
        )
    }

    @Test
    fun `issue 130 - enums emit a values() function in declaration order`() {
        // pocket2: BuffUtil.getBuffStats associates over BuffStat.values() - the call site
        // emits verbatim, but the enum table declared NO values function: a nil call the
        // moment the first unit spawned (the load harness constructs no stats).
        val lua = transpileSource(
            """
            enum class BuffStat(val wire: String) {
                ATK("atk"), DEF("def");

                companion object {
                    fun fromWire(wire: String): BuffStat =
                        values().find { it == wire } ?: error("unknown " + wire)
                }
            }

            fun all(): List<BuffStat> = BuffStat.values().toList()
            """,
        )
        assertContains(
            lua,
            "function BuffStat.values() return { BuffStat.ATK, BuffStat.DEF } end",
            message = "#130: the enum must declare values() in declaration order:\n$lua",
        )
        assertContains(
            lua,
            "function BuffStat.fromWire(wire)",
            message = "#131: enum COMPANION members must emit as statics on the enum table:\n$lua",
        )
    }

    @Test
    fun `issue 132 - sealed value-class unions erase and discriminate by runtime type`() {
        // The typed replacement for every TS `Integer | "item"` union: a sealed interface
        // with @JvmInline value-class implementors serializes as the raw wire values and
        // `when` is exhaustive at COMPILE time. Emission contract: construction and .value
        // reads erase to identity; `is` discriminates by the UNDERLYING runtime type
        // (ktox_isinstance would walk a metatable raw strings/numbers never have).
        val lua = transpileSource(
            """
            sealed interface Status

            @JvmInline
            value class Item(val value: String = "item") : Status

            @JvmInline
            value class Count(val value: Int) : Status

            fun describe(s: Status): String =
                when (s) {
                    is Item -> "item:" + s.value
                    is Count -> "count:" + (s.value + 1)
                }

            fun make(n: Int?): Status = if (n != null) Count(n) else Item()
            """,
        )
        // By the underlying value's KIND (core's VALUE_CLASS_KIND): an Int-backed class is the whole-number kind.
        assertContains(
            lua,
            "ktox_isKind(s, \"string\")",
            message = "#132: `is Item` must discriminate by the underlying runtime type:\n$lua",
        )
        assertContains(
            lua,
            "ktox_isKind(s, \"int\")",
            message = "#132: `is Count` must discriminate by the underlying runtime type:\n$lua",
        )
        assertFalse(
            lua.contains("ktox_isinstance"),
            "#132: no metatable walk may survive on erased values:\n$lua",
        )
        assertFalse(
            lua.contains("Count:new") || lua.contains("Item:new"),
            "#132: value-class construction must erase to the raw value:\n$lua",
        )
    }

    @Test
    fun `issue 99 - enum ordinal reads route through the sidecar table`() {
        // Enum entries are their wire strings at runtime (Type.FIRE == "FIRE"), so
        // `.ordinal` cannot be a field read — it resolves through the declaration-indexed
        // sidecar the enum emits (pocket2 TypeNumericIds: legacy panorama bundles want the
        // TS numeric ids, which are the declaration order).
        val lua = transpileSource(
            """
            enum class PocketType { NORMAL, FIRE, WATER }

            fun numericId(t: PocketType): Int {
                return t.ordinal
            }
            """,
        )
        assertContains(
            lua,
            "PocketType.__ktox_ordinal = { [PocketType.NORMAL] = 0, [PocketType.FIRE] = 1, [PocketType.WATER] = 2 }",
            message = "#99: the enum must emit its ordinal sidecar:\n$lua",
        )
        assertContains(
            lua,
            "PocketType.__ktox_ordinal[t]",
            message = "#99: the ordinal read must route through the sidecar:\n$lua",
        )
        assertFalse(lua.contains("t.ordinal"), "#99: a field read of .ordinal is nil at runtime:\n$lua")
    }

    @Test
    fun `issue 96 - takeUnless routes to the ktox helper like takeIf`() {
        // GameMode evolution gate: `unit.unitName.takeUnless { it == "" }` emitted a raw
        // `:takeUnless(...)` method call on a STRING — nil-method error inside the
        // CreatureLevelUp path every level-up.
        val lua = transpileSource(
            """
            fun species(name: String): String? {
                return name.takeUnless { it == "" }
            }
            """,
        )
        assertContains(
            lua,
            "ktox_takeUnless(",
            message = "#96: takeUnless must route to the runtime helper:\n$lua",
        )
        assertFalse(
            lua.contains(":takeUnless"),
            "#96: a method-form takeUnless is a nil call at runtime:\n$lua",
        )
    }

    @Test
    fun `issue 87 - interface default methods materialize on implementing classes`() {
        // pocket2 BattleEventListener shape: default no-op methods on the interface; a listener
        // overriding only SOME of them left the rest nil on instances — `listener:onBattleEnd(e)`
        // crashed the battle-end dispatch loop. Interfaces emit nothing, so the class must
        // materialize un-overridden defaults.
        val lua = transpileSource(
            """
            class TurnEvent(val turn: Int)

            interface Listener {
                fun onTurnStart(event: TurnEvent) {}

                fun onBattleEnd(event: TurnEvent) {}
            }

            class HalfListener : Listener {
                override fun onTurnStart(event: TurnEvent) {
                    println(event.turn)
                }
            }
            """,
        )
        assertContains(
            lua,
            "function HalfListener:onBattleEnd(event)",
            message = "#87: un-overridden interface default must materialize:\n$lua",
        )
        assertFalse(
            Regex("""function HalfListener:onTurnStart[\s\S]{0,400}function HalfListener:onTurnStart""")
                .containsMatchIn(lua),
            "#87: the class's own override must not be duplicated:\n$lua",
        )
    }

    @Test
    fun `issue 155 - interface default methods materialize on implementing OBJECTS`() {
        // pocket2 NoPassive shape: an `object` whose whole body IS the interface's defaults.
        // Objects inherit nothing at runtime, and only the CLASS path materialized defaults,
        // so the object emitted an EMPTY table and every call on it was nil.
        val lua = transpileSource(
            """
            interface Behavior {
                fun multiplier(): Float = 1f

                fun blocks(): Boolean = false
            }

            object Neutral : Behavior

            object PartlyCustom : Behavior {
                override fun blocks(): Boolean = true
            }
            """,
        )
        assertContains(
            lua,
            "function Neutral:multiplier()",
            message = "#155: an object taking a default wholesale must materialize it:\n$lua",
        )
        assertContains(
            lua,
            "function Neutral:blocks()",
            message = "#155: EVERY un-overridden default must materialize on the object:\n$lua",
        )
        assertContains(
            lua,
            "function PartlyCustom:multiplier()",
            message = "#155: a partial implementor still needs the rest:\n$lua",
        )
        assertFalse(
            Regex("""function PartlyCustom:blocks[\s\S]{0,400}function PartlyCustom:blocks""")
                .containsMatchIn(lua),
            "#155: the object's own override must not be duplicated:\n$lua",
        )
    }

    @Test
    fun `issue 178 - interface default PROPERTY getters materialize on implementors`() {
        // pocket2 PassiveBehavior/HasPerUnitBattleEvents shape: an interface property with a
        // getter BODY. A call site typed as the interface emits `x:getFoo()`, but only default
        // METHODS materialized, so every implementor that took the default answered a nil call.
        val lua = transpileSource(
            """
            interface Behavior {
                val reason: String? get() = null

                val scale: Float get() = 1f

                fun blocks(): Boolean = false
            }

            object Neutral : Behavior

            class Custom : Behavior {
                override val reason: String get() = "custom"
            }

            class FieldBacked(
                override val scale: Float,
            ) : Behavior
            """,
        )
        assertContains(
            lua,
            "function Neutral:getReason()",
            message = "#178: an object taking a default property wholesale must materialize it:\n$lua",
        )
        assertContains(
            lua,
            "function Custom:getScale()",
            message = "#178: a partial implementor still needs the rest:\n$lua",
        )
        assertFalse(
            Regex("""function Custom:getReason[\s\S]{0,400}function Custom:getReason""")
                .containsMatchIn(lua),
            "#178: the class's own override must not be duplicated:\n$lua",
        )
        // A CONSTRUCTOR `override val` is a FIELD: the interface default must not shadow it — but
        // an interface-typed read still calls `b:getScale()`, so the field owes the one-line
        // ACCESSOR (the fieldBackedAbstractProperties widening; it answers the field, never "1").
        assertContains(
            lua,
            "function FieldBacked:getScale() return self.scale end",
            message = "#178: a field-backed override owes the accessor an interface-typed read calls:\n$lua",
        )
        assertFalse(
            lua.contains("function FieldBacked:getScale()\n"),
            "#178: the interface default must not materialize over the field:\n$lua",
        )
    }

    @Test
    fun `issue 83 - a cross-file native-receiver extension property reads as a FREE getter`() {
        // ktox-dota-lib's `val BaseNPC.valid get() = …` shape: the extension lives in another
        // file/module and the receiver is a NATIVE class. Reads emitted a FIELD access
        // (`parent.valid` — nil) or a colon method on a class table the host never defines;
        // both faces must be the FREE getter (`CFixtureNPC_valid(recv)`).
        val lua = transpileTwo(
            "Lib.kt" to
                """
                val RenamedNPC.valid: RenamedNPC?
                    get() = this
                """,
            "Test.kt" to
                """
                fun gate(u: RenamedNPC): RenamedNPC? {
                    val unit = u.valid ?: return null
                    return unit
                }
                """,
        )
        assertContains(
            lua,
            "local unit = CFixtureNPC_valid(u)",
            message = "#83: native-receiver extension property must read as a FREE getter call:\n$lua",
        )
        assertFalse(
            lua.contains("u.valid") || lua.contains("u:valid"),
            "#83: field/method read of a native-receiver extension property is nil at runtime:\n$lua",
        )
    }

    @Test
    fun `issue 82 - generic-bound extension property emits on the bound's native class table`() {
        // ktox-dota-lib `val <T : BaseNPC> T.valid: T?` shape: the type-parameter receiver must
        // resolve through its extends-bound — the raw parameter name leaked into the emission
        // (`function T:valid()`, a method on a nonexistent global `T`).
        val lua = transpileSource(
            """
            external fun isValidEntity(entity: Any?): Boolean

            val <T : BaseNPC> T.valid: T?
                get() = if (isValidEntity(this)) this else null

            fun use(u: BaseNPC): Boolean {
                val v = u.valid ?: return false
                return v.isAlive
            }
            """,
        )
        assertContains(
            lua,
            "function BaseNPC_valid(self)",
            message = "#82: the declaration must land on the BOUND's class table:\n$lua",
        )
        assertContains(lua, "local v = BaseNPC_valid(u)", message = "#82: call site must be the free-call form:\n$lua")
        assertFalse(lua.contains("function T:"), "#82: the type parameter leaked into the emission:\n$lua")
    }

    @Test
    fun `issue 94 - a bare NativeName on a cross-file ctor val renames the FIELD, not an accessor`() {
        // pocket2 shared event classes: `@NativeName("PlayerID") val playerId: PlayerID = …`
        // models the ENGINE-INJECTED wire key. The value arrives as a plain table field —
        // reads must emit `data.PlayerID` (field rename); an accessor call
        // (`data:PlayerID()`) indexes a function that never exists on a wire table.
        val lua = transpileTwo(
            "Events.kt" to
                """
                @JvmInline
                value class PlayerID(val value: Int)

                data class PurchaseRequest(
                    val index: Int,
                    @NativeName("PlayerID")
                    val playerId: PlayerID = PlayerID(-1),
                )
                """,
            "Test.kt" to
                """
                class EventKey<T>

                val PURCHASE: EventKey<PurchaseRequest> = EventKey()

                fun <T> listenTo(key: EventKey<T>, cb: (Int, T) -> Unit) {
                }

                fun handle(data: PurchaseRequest): Int {
                    return data.playerId.value + data.index
                }

                fun wire() {
                    listenTo(PURCHASE) { _, data ->
                        println(data.playerId.value)
                    }
                }
                """,
        )
        assertContains(
            lua,
            "data.PlayerID",
            message = "#94: the bare rename must read the wire FIELD:\n$lua",
        )
        assertFalse(
            lua.contains("data:PlayerID()") || lua.contains("data.PlayerID()"),
            "#94: an accessor call can never resolve on a wire table (found the LAMBDA-typed " +
                "read misclassified as an accessor):\n$lua",
        )
    }

    @Test
    fun `issue 94 - the bare rename stays a FIELD when the event class is ALSO compiled on the classpath`() {
        // pocket2's REAL face: :shared events are in resolutionSources AND compiled on the
        // transpiler classpath. The compiled class carries the bare @NativeName only on the
        // synthetic `getPlayerId-<hash>${'$'}annotations()` carrier (mangled because the property
        // type is a VALUE CLASS) — the accessor-detection prefix match `get<Name>-…` swallowed
        // the carrier and reclassified the field rename as an accessor CALL (`data:PlayerID()`).
        val lua = transpileTwo(
            "Events.kt" to
                """
                @JvmInline
                value class FixtureWireID(val value: Int)

                data class FixtureWireEvent(
                    val index: Int,
                    @NativeName("PlayerID")
                    val playerId: FixtureWireID = FixtureWireID(-1),
                )
                """,
            "Test.kt" to
                """
                fun handle(data: FixtureWireEvent): Int {
                    return data.playerId.value + data.index
                }
                """,
        )
        assertContains(
            lua,
            "data.PlayerID",
            message = "#94(classpath): the bare rename must read the wire FIELD:\n$lua",
        )
        assertFalse(
            lua.contains("data:PlayerID()") || lua.contains("data.PlayerID()"),
            "#94(classpath): the compiled carrier method reclassified the rename as an accessor:\n$lua",
        )
    }

    @Test
    fun `issue 93 - Indexed helpers pass the KOTLIN 0-based index to the lambda`() {
        // pocket2 sendInTheClones: `units.mapIndexed { i, u -> clone(u, locations[i]) }` —
        // ktox_mapIndexed passed the LUA 1-based i while the emitted read `locations[(i)+1]`
        // converts the KOTLIN 0-based contract: every clone landed one slot over and the
        // last indexed past the list ("2nd unit's pokeball in an invalid bench slot").
        // ktox_withIndex already used `i - 1` — the lambda-taking helpers must match.
        val lib =
            checkNotNull(javaClass.classLoader.getResourceAsStream("ktox-lib.lua")) { "ktox-lib.lua resource" }
                .bufferedReader()
                .readText()
        for (helper in listOf(
            "ktox_forEachIndexed", "ktox_mapIndexed", "ktox_filterIndexed", "ktox_filterIndexedTo",
            "ktox_mapIndexedTo", "ktox_mapIndexedNotNull", "ktox_mapIndexedNotNullTo",
            "ktox_flatMapIndexed", "ktox_flatMapIndexedTo", "ktox_foldIndexed",
            "ktox_reduceIndexed", "ktox_reduceIndexedOrNull", "ktox_runningFoldIndexed",
        )) {
            val body = lib.substringAfter("function $helper(").substringBefore("\nend")
            assertTrue(
                body.contains("fn(i - 1"),
                "#93: $helper must pass the KOTLIN 0-based index (fn(i - 1, …)):\n$body",
            )
        }
    }

    @Test
    fun `issue 92 - extension members on a VALUE-CLASS receiver emit as free functions`() {
        // pocket2 wants `val PlayerID.pocketPlayer` / `EntityIndex.toEntity` sugar. A value
        // class is IDENTITY at runtime (a raw number/string) — no class table can ever carry
        // a colon method, so both the declaration and every read must take the free-call
        // route, keyed by the value class's simple name.
        val lua = transpileSource(
            """
            @JvmInline
            value class PlayerID(val value: Int)

            val registry = mutableMapOf<Int, String>()

            val PlayerID.playerName: String?
                get() = registry[this.value]

            fun greet(id: PlayerID): String {
                return id.playerName ?: "unknown"
            }
            """,
        )
        assertContains(
            lua,
            "function PlayerID_playerName(self)",
            message = "#92: the declaration must be a free function keyed by the value-class name:\n$lua",
        )
        assertContains(
            lua,
            "PlayerID_playerName(id)",
            message = "#92: reads must call the free getter (no class table exists at runtime):\n$lua",
        )
        assertFalse(
            lua.contains("id:playerName") || lua.contains("function PlayerID:playerName"),
            "#92: colon dispatch on a value-class receiver can never resolve:\n$lua",
        )
    }

    @Test
    fun `issue 91 - entry chains keep coherent representations across lambda styles`() {
        // pocket2 AbilityUtil.whitelistedMoves: a destructured entries-filter (map-routed,
        // MAP-represented result) followed by a NON-destructured record map. The plain
        // ktox_map over the hash-part map iterated nothing — every move list came back {}
        // and every move-selector dropdown was empty.
        val producer = transpileSource(
            """
            class Cfg {
                val learnSet: Map<String, Int> = mapOf()
            }

            val configs = mutableMapOf<String, Cfg>()
            val whitelist = listOf("tackle")

            fun whitelisted(name: String): List<Pair<String, Int>> {
                return configs[name]!!.learnSet.entries
                    .filter { (abilityName, _) -> whitelist.contains(abilityName) }
                    .map { Pair(it.key, it.value) }
            }
            """,
        )
        assertContains(
            producer,
            "ktox_mapFilter(",
            message = "#91: the destructured entries-filter keeps the map (k, v) route:\n$producer",
        )
        assertContains(
            producer,
            "ktox_map(ktox_entries(",
            message = "#91: the record map over a MAP-represented intermediate must materialize " +
                "its entry array first:\n$producer",
        )
    }

    @Test
    fun `issue 91 - destructured lambdas over a Pair list unpack records positionally`() {
        // pocket2 AbilityUtil.currentMoveList: destructured filters/maps over the
        // List<Pair> from whitelistedMoves map-routed to ktox_mapFilter — pairs() over the
        // ARRAY bound k to indices and v to the Pair record.
        val consumer = transpileSource(
            """
            fun consume(ps: List<Pair<String, Int>>): List<String> {
                return ps
                    .filter { (k, v) -> v > 0 && k != "" }
                    .map { (k, _) -> k }
            }
            """,
        )
        assertFalse(
            consumer.contains("ktox_mapFilter") || consumer.contains("ktox_mapTransform"),
            "#91: a POSITIVELY list-typed receiver must not take the map route:\n$consumer",
        )
        assertContains(
            consumer,
            "__ktox_e[1]",
            message = "#91: the destructured Pair element unpacks positionally:\n$consumer",
        )
    }

    @Test
    fun `issue 90 - statement elvis-jump on a safe-call chain parenthesizes the nil guard`() {
        // pocket2 GameMode shape: `configs[name]?.evoLevel?.takeIf { ... } ?: return` in
        // STATEMENT position. Safe-call chains render as `guard and value or nil`, and Lua's
        // `==` binds TIGHTER than `and`/`or` — the unparenthesized guard emitted
        // `... or nil == nil`, i.e. `... or true`: an always-true condition that jumped
        // unconditionally (evolution never fired).
        val lua = transpileSource(
            """
            class Cfg {
                var evoLevel: Int? = null
            }

            val configs = mutableMapOf<String, Cfg>()

            fun gate(name: String, level: Int) {
                configs[name]?.evoLevel?.takeIf { it <= level } ?: return
                println("evolving")
            }
            """,
        )
        assertFalse(
            lua.contains("or nil == nil"),
            "#90: unparenthesized guard parses as `chain or (nil == nil)` — always jumps:\n$lua",
        )
        assertContains(
            lua,
            ") == nil then",
            message = "#90: the lowered chain must be parenthesized before `== nil`:\n$lua",
        )
    }

    @Test
    fun `issue 80 - lambda-tail if with fallible multi-statement branches takes the closure form`() {
        // pocket2 GameMode shape: a forEach-tail if/else emitted as `cond and IIFE1() or IIFE2()`
        // — when IIFE1 returns nil (a Unit branch), BOTH branches ran; when the condition was
        // true-with-nil-then, NEITHER did. The closure form runs exactly one branch.
        val lua = transpileSource(
            """
            fun seed(xs: List<String>, flag: Boolean) {
                xs.forEach { x ->
                    if (flag) {
                        println(x)
                        println("fresh")
                    } else {
                        println(x)
                        println("recorded")
                    }
                }
            }
            """,
        )
        assertFalse(
            Regex(""" and \(function""").containsMatchIn(lua),
            "#80: and/or chaining of branch IIFEs is unsound:\n$lua",
        )
        assertContains(lua, "if flag then", message = "#80: branches must sit inside a real if:\n$lua")
    }

    @Test
    fun `issue 79 - list-typed property concatenation emits ktox_plus not arithmetic`() {
        // pocket2 PocketBattleImplV2 shape: `playerUnits + opponentUnits` on List-typed
        // PROPERTIES emitted a raw Lua `+` — arithmetic on a table. The constructor-shape
        // checks (listOf(...) + x) never saw type-resolved operands.
        val lua = transpileSource(
            """
            class Battle {
                val playerUnits: MutableList<String> = mutableListOf()
                val opponentUnits: MutableList<String> = mutableListOf()

                fun all(): List<String> = playerUnits + opponentUnits
            }
            """,
        )
        assertContains(
            lua,
            "ktox_plus(self.playerUnits, self.opponentUnits)",
            message = "#79: list concatenation must lower to ktox_plus:\n$lua",
        )
        assertFalse(
            lua.contains("self.playerUnits + self.opponentUnits"),
            "#79: raw + on tables is a Lua arithmetic error:\n$lua",
        )
    }

    @Test
    fun `issue 78 - subtype argument must not drop the source member for the extern rename`() {
        // pocket2 UnitUtil shape: object UnitUtil declares `fun isAlive(unit: BaseNPC?)` while
        // the classpath extern BaseNPC carries @get:NativeName("IsAlive"). Called with an
        // argument typed as a SOURCE interface refining BaseNPC, the simple-name overload
        // matcher flagged a "known mismatch" (PocketNPC != BaseNPC), dropped the source symbol,
        // and the extern rename hijacked the call: `UnitUtil.IsAlive(u)` / bare `IsAlive(unit)`
        // — nil at runtime. A subtype argument is CONFORMANT.
        val lua = transpileSource(
            """
            interface PocketNPC : BaseNPC

            object UnitUtil {
                fun isAlive(unit: BaseNPC?): Boolean {
                    return unit != null && unit.isAlive
                }

                fun tryUse(unit: PocketNPC) {
                    if (isAlive(unit)) {
                        unit.removeSelf()
                    }
                }
            }

            fun check(units: List<PocketNPC>): List<PocketNPC> {
                return units.filter { u -> UnitUtil.isAlive(u) }
            }
            """,
        )
        assertContains(
            lua,
            "UnitUtil.isAlive(u)",
            message = "#78: qualified call with a subtype arg must keep the source member:\n$lua",
        )
        assertContains(
            lua,
            "UnitUtil.isAlive(unit)",
            message = "#78: bare same-object call with a subtype arg must qualify, not rename:\n$lua",
        )
        assertFalse(
            lua.contains("UnitUtil.IsAlive(") || Regex("""(?<![:.\w])IsAlive\(""").containsMatchIn(lua),
            "#78: the extern rename hijacked the source helper:\n$lua",
        )
    }

    @Test
    fun `issue 142 - a when STATEMENT inside a lambda body stays inside the lambda`() {
        // pocket2 MoveSelector: a subject-less `when {}` statement mid-lambda (sequence map)
        // was written to the ENCLOSING function's writer — hoisted ABOVE the chain, reading
        // locals that do not exist yet (nil-compare crash) and never scoring inside the map.
        val lua = transpileSource(
            """
            fun score(xs: List<Int>): List<Int> {
                return xs.map { v ->
                    var p = 0
                    when {
                        v > 10 -> p += 100
                        else -> p += 1
                    }
                    p
                }
            }
            """,
        )
        val mapAt = lua.indexOf("ktox_map(")
        val whenAt = lua.indexOf("v > 10")
        kotlin.test.assertTrue(mapAt >= 0 && whenAt >= 0, "#142: expected a map call and the when condition:\n$lua")
        kotlin.test.assertTrue(
            whenAt > mapAt,
            "#142: the when body escaped the lambda — emitted BEFORE the map chain:\n$lua",
        )
    }

    @Test
    fun `issue 143 - as-safe-cast to a value class discriminates by underlying type`() {
        // `(x as? AccuracyPercent)` — value classes ELIDE (no lua global), so the
        // `ktox_as_instance(x, AccuracyPercent)` form indexes nil and returns nil ALWAYS
        // (accuracy silently read as 100 for every move). Must typeof-discriminate like `is`.
        val lua = transpileSource(
            """
            sealed interface Acc

            @JvmInline
            value class AccPercent(val value: Int) : Acc

            fun f(a: Acc): Int {
                val p = (a as? AccPercent)?.value
                return p ?: -1
            }
            """,
        )
        assertContains(lua, "type(", message = "#143: value-class as? must typeof-check:\n$lua")
        assertContains(lua, "\"int\"", message = "#143: an Int underlying value is the whole-number kind:\n$lua")
        assertFalse(
            lua.contains("ktox_as_instance"),
            "#143: ktox_as_instance on an elided value class is always-nil:\n$lua",
        )
        // #146: the `.value` read through the cast must ELIDE to identity — the cast result
        // IS the erased primitive, and indexing `.value` on a lua number is a runtime error.
        assertFalse(
            lua.contains(".value"),
            "#146: value-class property read through the cast must elide:\n$lua",
        )
    }

    @Test
    fun `issue 144 - Map getValue routes through a loud helper`() {
        // `m.getValue(k)` emitted a colon METHOD call on a plain table — nil method at
        // runtime. Kotlin getValue throws on a missing key, so the helper must be loud.
        val lua = transpileSource(
            """
            fun f(m: Map<String, Int>): Int {
                return m.getValue("k")
            }
            """,
        )
        assertContains(lua, "ktox_getValue(m, \"k\")", message = "#144: getValue must route to the lib:\n$lua")
        assertFalse(lua.contains(":getValue("), "#144: no colon method call on a table:\n$lua")
    }

    @Test
    fun `issue 147 - a 3-ary destructuring lambda dispatches through componentN`() {
        // pocket2 MoveSelector: `.map { (ability, data, calc) -> … }` over a class declaring
        // operator componentN. The parameter-list expansion emitted `function(a, b, c)` for a
        // ONE-argument callback (b/c nil), and record stamps unpack positionally — a class
        // instance is neither. Core rewrites to a plain param + componentK() locals.
        val lua = transpileSource(
            """
            class Option(val name: String, val power: Int, val speed: Int) {
                operator fun component1(): String = name
                operator fun component2(): Int = power
                operator fun component3(): Int = speed
            }

            fun f(options: List<Option>): List<Int> {
                return options
                    .asSequence()
                    .map { (name, power, speed) -> power + speed + name.length }
                    .toList()
            }
            """,
        )
        assertContains(lua, ":component1()", message = "#147: entries must read through componentN:\n$lua")
        assertContains(lua, ":component3()", message = "#147: entries must read through componentN:\n$lua")
        assertFalse(
            lua.contains("function(name, power, speed)"),
            "#147: a one-argument callback must not expand the entries into parameters:\n$lua",
        )
    }

    @Test
    fun `issue 148 and 152 - an interface-implementing object is instance-like on both sides`() {
        // #148 first surfaced the mismatch through a top-level val alias; #152 generalizes:
        // an object WITH supertypes participates in interface dispatch, so its members
        // DEFINE colon and every reference (direct, alias, param) dispatches colon — one
        // consistent instance-like convention, arguments never shift.
        val lua = transpileSource(
            """
            interface Rules {
                fun pick(a: Int, b: Int): Int
            }

            object Gen1Rules : Rules {
                override fun pick(a: Int, b: Int): Int = a + b
            }

            val active: Rules = Gen1Rules

            fun f(): Int {
                return active.pick(1, 2)
            }
            """,
        )
        assertContains(lua, "function Gen1Rules:pick", message = "#152: interface members define COLON:\n$lua")
        assertContains(lua, "active:pick(1, 2)", message = "#152: alias calls dispatch COLON to match:\n$lua")
        assertFalse(lua.contains("active.pick("), "#152: a dot call against a colon def shifts arguments:\n$lua")
    }

    @Test
    fun `issue 150 - an else-less when EXPRESSION emits a loud NoWhenBranchMatched fallback`() {
        // Kotlin proves exhaustiveness at COMPILE time, but untyped lua callers can pass
        // out-of-vocabulary values into the emitted function — Kotlin's runtime answer is
        // NoWhenBranchMatchedException; falling through silently returned nil.
        val lua = transpileSource(
            """
            enum class Code {
                ALPHA,
                BETA,
            }

            fun pick(c: Code): Int =
                when (c) {
                    Code.ALPHA -> 1
                    Code.BETA -> 2
                }
            """,
        )
        assertContains(lua, "NoWhenBranchMatched", message = "#150: the fallback must be loud:\n$lua")
        assertContains(lua, "error(", message = "#150: the fallback must throw:\n$lua")
    }

    @Test
    fun `issue 151 - an extension property on a SOURCE-declared extern emits the free face`() {
        // pocket2 `val PocketUnit.moves`: PocketUnit is a SOURCE interface with a class-level
        // @NativeName (table-less at runtime). The classpath-only #95 classifier missed it,
        // emitting `function PocketUnit:moves()` — indexing a nil global AT LOAD, killing
        // every file that requires the extension's module.
        val lua = transpileTwo(
            "Externs.kt" to
                """
                @NativeName("SourceNpc")
                interface SourceNpc {
                    @NativeName("GetLevel")
                    fun getLevel(): Int = externalSource()
                }
                """,
            "Test.kt" to
                """
                val SourceNpc.doubled: Int
                    get() = getLevel() * 2

                fun f(u: SourceNpc): Int {
                    return u.doubled
                }
                """,
        )
        assertContains(
            lua,
            "function SourceNpc_doubled(self)",
            message = "#151: source-extern receiver must emit the FREE face:\n$lua",
        )
        assertContains(lua, "SourceNpc_doubled(u)", message = "#151: the call site must route to the free face:\n$lua")
        assertFalse(
            lua.contains("function SourceNpc:"),
            "#151: a colon install indexes a nil global at load:\n$lua",
        )
    }

    @Test
    fun `issue 153 - removeFirst family and explicit invoke on function values`() {
        // pocket2 FullTurn: `queue.removeFirst().invoke()` — removeFirst was unmapped
        // (nil method) and `.invoke()` emitted a method call on a FUNCTION VALUE.
        val lua = transpileSource(
            """
            fun drain(queue: MutableList<() -> String>): String {
                if (queue.isEmpty()) return "done"
                return queue.removeFirst().invoke()
            }

            fun tail(queue: MutableList<Int>): Int? = queue.removeLastOrNull()
            """,
        )
        assertContains(lua, "ktox_removeFirst(queue)", message = "#153: removeFirst routes to the lib:\n$lua")
        assertContains(lua, "ktox_removeFirst(queue)()", message = "#153: invoke IS the direct call:\n$lua")
        assertContains(lua, "ktox_removeLastOrNull(queue)", message = "#153: OrNull variant routes:\n$lua")
        assertFalse(lua.contains(":invoke("), "#153: no method-form invoke on a function value:\n$lua")
    }

    @Test
    fun `issue 154 - when with a bound subject variable`() {
        // pocket2 FullTurn: `when (val delay = TURN_DELAYS[result])` — the subject is a
        // KtProperty, not an expression, and died as an unsupported construct. The binding
        // renders as an ordinary local; branches compare against the bound name.
        val lua = transpileSource(
            """
            val DELAYS: Map<String, Float> = mapOf("cast" to 1.1f)

            var seen: Float = 0f

            fun delayFor(result: String): Float =
                when (val delay = DELAYS[result]) {
                    null -> 0f
                    else -> delay
                }

            fun run(result: String) {
                when (val delay = DELAYS[result]) {
                    null -> seen = -1f
                    else -> seen = delay
                }
            }
            """,
        )
        assertContains(lua, "local delay = ", message = "#154: the subject binds as a local:\n$lua")
        assertContains(lua, "delay == nil", message = "#154: branches compare the bound name:\n$lua")
    }

    @Test
    fun `issue 155 - private-set var write emits a FIELD write, never an accessor-call LHS`() {
        // pocket2 PocketBattleImplV2: `override var resolved = false; private set` overriding
        // an interface val. The bare write `resolved = true` emitted `self:getResolved() = true`
        // (a call on the LHS - invalid lua). A visibility-only accessor has no body; the
        // property is FIELD-backed on both sides (#152 invariant).
        val lua = transpileTwo(
            "Coordinator.kt" to
                """
                class Coordinator(private val battles: List<Battle>) {
                    val resolved: Boolean get() = battles.find { b -> !b.resolved } == null
                }
                """,
            "BattleImpl.kt" to
                """
                interface Battle {
                    val resolved: Boolean
                }

                class BattleImpl : Battle {
                    override var resolved: Boolean = false
                        private set

                    fun resolve() {
                        resolved = true
                    }

                    fun check(): Boolean = resolved
                }
                """,
        )
        assertContains(lua, "self.resolved = true", message = "#155: the write is a FIELD write:\n$lua")
        assertFalse(lua.contains("getResolved() ="), "#155: no accessor call on an assignment LHS:\n$lua")
        assertContains(lua, "return self.resolved", message = "#155: reads stay FIELD reads:\n$lua")
    }

    @Test
    fun `issue 156 - bare self-calls inside an instance-like object dispatch COLON`() {
        // pocket2 GreedyMoveChooser (an object WITH a supertype, #152 instance-like): members
        // define COLON, but a bare call to a sibling member emitted `Obj.member(args)` - a dot
        // call against a colon def shifts every argument by one (unit became self, ruleset nil).
        val lua = transpileSource(
            """
            interface Chooser {
                fun choose(unit: String, target: String): String
            }

            object GreedyChooser : Chooser {
                override fun choose(unit: String, target: String): String = score(unit, target)

                fun score(unit: String, target: String): String = unit + target
            }

            object PlainUtil {
                fun outer(a: Int): Int = inner(a)

                fun inner(a: Int): Int = a + 1
            }
            """,
        )
        assertContains(lua, "GreedyChooser:score(unit, target)", message = "#156: instance-like self-call is COLON:\n$lua")
        assertFalse(lua.contains("GreedyChooser.score("), "#156: a dot call against a colon def shifts arguments:\n$lua")
        assertContains(lua, "PlainUtil.inner(a)", message = "#156: plain objects keep DOT statics:\n$lua")
    }

    @Test
    fun `issue 157 - complex-receiver safe chains in expression position desugar via IIFE`() {
        // pocket2 PocketGameStateMachine: `transitions[s]?.find { … }?.resolveAfterDuration()`
        // as a constructor ARGUMENT flattened to nested `X ~= nil and … or nil` text with the
        // whole prior chain spliced in as the next step's receiver — invalid Lua
        // (`… or nil:resolveAfterDuration()`). A call-expression receiver also re-evaluated
        // (#149's double eval). Complex receivers must desugar through the temp chain.
        val lua = transpileSource(
            """
            class Transition {
                val hasAfterDuration: Boolean = false

                fun resolveAfterDuration(): Float? = null
            }

            class Machine(private val transitions: Map<String, List<Transition>>) {
                fun durationFor(state: String): Float? =
                    describe(transitions[state]?.find { it.hasAfterDuration }?.resolveAfterDuration())

                private fun describe(duration: Float?): Float? = duration
            }

            class Counter {
                private var hits: Int = 0

                fun next(): Counter? {
                    hits += 1
                    return this
                }

                fun tally(): Int = hits

                fun probe(): Int? {
                    var total: Int? = 0
                    total = next()?.tally()
                    return total
                }
            }
            """,
        )
        assertFalse(lua.contains("or nil:"), "#157: no accessor call on a nil-degraded chain:\n$lua")
        assertContains(lua, "local __t0", message = "#157: the chain desugars through temps:\n$lua")
        assertFalse(
            lua.contains("self:next() ~= nil and self:next()"),
            "#149/#157: a call receiver must evaluate ONCE:\n$lua",
        )
    }

    @Test
    fun `issue 158 - safe invoke on a nullable function value is a direct call`() {
        // pocket2 PocketStateTransition: `afterDurationFn?.invoke() ?: afterDuration` emitted
        // `self.afterDurationFn:invoke()` - a METHOD call on a plain function value (nil
        // method at runtime, swallowed by the Timers pcall so the state machine silently
        // stopped notifying listeners). #153 classified only plain-dot `.invoke()`.
        val lua = transpileSource(
            """
            class Transition(
                val afterDuration: Float? = null,
                val afterDurationFn: (() -> Float)? = null,
            ) {
                fun resolveAfterDuration(): Float? = afterDurationFn?.invoke() ?: afterDuration
            }
            """,
        )
        assertFalse(lua.contains(":invoke("), "#158: no method-form invoke on a function value:\n$lua")
        assertContains(lua, "self.afterDurationFn(", message = "#158: the safe invoke IS the direct call:\n$lua")
    }

    @Test
    fun `issue 158b - safe invoke through a QUALIFIED function-typed ctor property`() {
        // pocket2 DamageCalculator: `abilityData.powerCalculator?.invoke(a, d)` — the
        // oracle misses @KtoxDataFile config receivers, so the temp-chain step emitted
        // `__t0:invoke(...)` (index-a-function crash). The PSI declared-type fallback
        // classifies the ctor val's FUNCTION type.
        val lua = transpileTwo(
            "Config.kt" to
                """
                class MoveData(
                    val basePower: Int,
                    val powerCalculator: ((Int, Int) -> Int)? = null,
                )
                """,
            "Calc.kt" to
                """
                class Calc(
                    private val moveData: MoveData,
                ) {
                    fun power(a: Int, d: Int): Int =
                        moveData.powerCalculator?.invoke(a, d) ?: moveData.basePower
                }
                """,
        )
        assertFalse(lua.contains(":invoke("), "#158b: no method-form invoke on the function value:\n$lua")
        assertContains(lua, "__t0(a, d)", message = "#158b: the temp-chain step calls the function directly:\n$lua")
    }

    @Test
    fun `issue 168 - list plusAssign with a class-instance element appends, never map-merges`() {
        // pocket2 BattleCoordinator: `battles += battle` on an EMPTY MutableList — the
        // runtime kind-sniffing helper saw a string-keyed table element and MAP-MERGED the
        // battle's FIELDS into the list; #battles stayed 0, so `resolved` was trivially
        // true (instant round end, no cleanup, leaked battle modifiers). Static LIST
        // typing must classify element-append at COMPILE time.
        val lua = transpileSource(
            """
            class Battle(
                val id: Int,
            )

            object Coordinator {
                private var battles: MutableList<Battle> = mutableListOf()

                fun add(battle: Battle) {
                    battles += battle
                }

                fun merge(more: List<Battle>) {
                    battles += more
                }

                fun count(): Int = battles.size
            }
            """,
        )
        // The append and the concat are both IN PLACE now: `battles` is a field of an object, and the rebinding
        // form these lines used to pin (`battles = ktox_listAppend(battles, battle)`) only ever reached the name it
        // was written on, which for this very shape is the field nobody else reads through.
        assertContains(lua, "ktox_add(Coordinator.battles, battle)", message = "#168: element append is static:\n$lua")
        assertContains(lua, "ktox_addAll(Coordinator.battles, more)", message = "#168: collection concat stays concat:\n$lua")
        assertFalse(
            lua.contains("ktox_plusAssign(Coordinator.battles"),
            "#168: no runtime kind-sniffing for a statically-typed list:\n$lua",
        )
    }

    @Test
    fun `issue 169 - free-face extension reads keep the free form inside temp-chain safe calls`() {
        // pocket2 DamageCalculator: `unitToCheck.asPocketUnit?.battleData` — battleData is a
        // free-face extension property (#86), but the temp-chain renderer ignored the
        // FREE_FUNCTION_CALL stamp (it lives on the QUALIFIED node, the step's parent) and
        // emitted `__t1:PocketUnit_battleData()` — a nil METHOD on the temp at runtime.
        // The flat safe fallback already handled the stamp; only the temp-chain path missed it.
        val lua = transpileTwo(
            "Ext.kt" to
                """
                @NativeName("PocketUnit")
                interface PocketUnit {
                    @NativeName("GetUnitName")
                    fun unitName(): String
                }

                val PocketUnit.tag: String
                    get() = unitName()
                """,
            "Consumer.kt" to
                """
                class Holder(
                    val unit: PocketUnit?,
                )

                fun describe(w: Holder): String {
                    val tag = w.unit?.tag
                    if (tag != null) return tag
                    return "none"
                }
                """,
        )
        assertContains(lua, "PocketUnit_tag(__t0)", message = "#169: the temp is the free face's ARGUMENT:\n$lua")
        assertFalse(lua.contains(":PocketUnit_tag("), "#169: no method-form call on the temp:\n$lua")
    }

    @Test
    fun `issue 159 - bare accessor-property use inside an object targets the object table`() {
        // pocket2 PocketGameStateMachine: `var state get()/set()` on a plain object, assigned
        // bare inside a member (`state = t.targetState`). The write emitted `self:setState(x)`
        // - `self` is a nil global in a dot-static member, so every transition died at
        // runtime (swallowed by the Timers pcall). Object accessors live on the object table.
        val lua = transpileSource(
            """
            var backing: Int = 0

            object Machine {
                var state: Int
                    get() = backing
                    set(value) {
                        backing = value
                    }

                fun advance(next: Int) {
                    state = next
                }

                fun current(): Int = state
            }
            """,
        )
        assertContains(lua, "Machine.setState(next)", message = "#159: the bare write targets the object table:\n$lua")
        assertContains(lua, "Machine.getState()", message = "#159: the bare read targets the object table:\n$lua")
        assertFalse(lua.contains("self:setState"), "#159: no phantom self in a dot-static member:\n$lua")
    }

    @Test
    fun `issue 160 - indexed access on an object with declared index operators routes through them`() {
        // pocket2 BattleListenerRegistry: `Registry[eid] = battle` emitted a RAW bracket write
        // onto the object's own table while `operator fun get` read the backing map — every
        // lookup missed, silently. Indexed syntax on an object declaring operator get/set
        // must call the operators.
        val lua = transpileTwo(
            "Registry.kt" to
                """
                object Registry {
                    private var byId = mutableMapOf<Int, String>()

                    operator fun set(id: Int, name: String) {
                        byId[id] = name
                    }

                    operator fun get(id: Int): String? = byId[id]
                }
                """,
            "Caller.kt" to
                """
                fun record(id: Int, name: String) {
                    Registry[id] = name
                }

                fun lookup(id: Int): String? = Registry[id]
                """,
        )
        assertContains(lua, "Registry.set(id, name)", message = "#160: the indexed store calls the operator:\n$lua")
        assertContains(lua, "Registry.get(id)", message = "#160: the indexed read calls the operator:\n$lua")
        assertFalse(lua.contains("Registry[id]"), "#160: no raw bracket access on the object table:\n$lua")
    }

    @Test
    fun `issue 162 - member-imported object functions qualify to the object table`() {
        // pocket2 BattleCoordinator: `import ...UnitUtil.removeModifier` + bare
        // `removeModifier(it, X)` emitted a bare nil GLOBAL, silently — every battle-start
        // round crashed inside the Timers pcall.
        val lua = transpileTwo(
            "Util.kt" to
                """
                package com.example

                object Util {
                    fun removeThing(name: String): String = name
                }
                """,
            "Caller.kt" to
                """
                package com.example

                import com.example.Util.removeThing

                fun cleanup(names: List<String>) {
                    names.forEach { removeThing(it) }
                }
                """,
        )
        assertContains(lua, "Util.removeThing(it)", message = "#162: the bare call qualifies to the object:\n$lua")
        assertFalse(
            lua.contains("return removeThing(it)"),
            "#162: no bare global call for a member-imported object function:\n$lua",
        )
    }

    @Test
    fun `issue 163 - extension free faces require a POSITIVE receiver-type match`() {
        // pocket2 UnitUtil.toData: `cfg.types` on a CONFIG data object was hijacked by
        // `val PocketUnit.types` (name-matched extension) and called FindAllModifiers on a
        // plain table at runtime. A plain field read must stay a field read.
        val lua = transpileTwo(
            "Ext.kt" to
                """
                @NativeName("PocketUnit")
                interface PocketUnit {
                    @NativeName("GetUnitName")
                    fun unitName(): String
                }

                val PocketUnit.types: List<String>
                    get() = listOf(unitName())
                """,
            "Consumer.kt" to
                """
                open class BaseCfg(
                    val types: List<String>,
                )

                class UnitCfg(
                    types: List<String>,
                ) : BaseCfg(types)

                val UnitCfgs: Map<String, UnitCfg> = mapOf()

                fun describe(name: String): List<String> {
                    val cfg = UnitCfgs[name]!!
                    return cfg.types
                }

                fun describeParam(cfg: UnitCfg): List<String> = cfg.types

                fun unitTypes(u: PocketUnit): List<String> = u.types
                """,
        )
        assertContains(lua, "return cfg.types", message = "#163: the config field stays a FIELD read:\n$lua")
        assertContains(lua, "PocketUnit_types(u)", message = "#163: the REAL receiver keeps the free face:\n$lua")
        assertFalse(lua.contains("PocketUnit_types(cfg)"), "#163: no extension hijack of a plain field:\n$lua")
    }

    @Test
    fun `issue 165 - Type-qualified member references take the receiver as first argument`() {
        // pocket2 BattleCoordinator: `forEach(PocketUnit::destroy)` emitted
        // `function(...) return PocketUnit:Destroy(...) end` — the TYPE table as receiver
        // (nil global extern at runtime). Object-qualified refs stay detached statics.
        val lua = transpileSource(
            """
            @NativeName("CBaseEntity")
            interface Ent {
                @NativeName("Destroy")
                fun destroy()
            }

            object Cleaner {
                fun wipe(e: Ent) {
                    e.destroy()
                }
            }

            fun clearAll(ents: List<Ent>) {
                ents.forEach(Ent::destroy)
                ents.forEach(Cleaner::wipe)
            }
            """,
        )
        // Re-pinned on #253's lowered shape: the reference is the member ACCESS now, so the vararg
        // spread is gone (the arity is known) and the receiver is the synthesized parameter. Same
        // dispatch, same engine name, one argument slot instead of an unbounded forward.
        assertContains(lua, "return __ktox_r:Destroy()", message = "#165: unbound ref binds arg1:\n$lua")
        assertContains(lua, "Cleaner.wipe", message = "#165: object refs stay detached statics:\n$lua")
        assertFalse(lua.contains("Ent:Destroy"), "#165: never the TYPE table as receiver:\n$lua")
    }

    @Test
    fun `issue 166 - implicit-this bare calls inside extension bodies bind the receiver`() {
        // ktox-dota-lib `val BaseNPC.modifiers get() = findAllModifiers()` emitted
        // `return FindAllModifiers()` — natively RENAMED but receiverless. pocket2's
        // `val PocketUnit.battleData get() = findModifier(...)` emitted the bare source
        // name. Both nil globals at runtime.
        val lua = transpileSource(
            """
            @NativeName("CBaseEntity")
            interface Ent {
                @NativeName("GetHealth")
                fun health(): Int
            }

            @NativeName("IsValidEntity")
            fun isValidEntity(entity: Ent?): Boolean = externalSource()

            val Ent?.living: Boolean
                get() = this != null && isValidEntity(this)

            fun Ent.tagged(prefix: String): String = prefix + health()

            val Ent.doubled: Int
                get() = health() * 2

            val Ent.viaExtension: String
                get() = tagged("hp:")
            """,
        )
        assertContains(lua, "self:GetHealth()", message = "#166: the bare member call binds the receiver:\n$lua")
        assertFalse(lua.contains("return GetHealth()"), "#166: no receiverless renamed global:\n$lua")
        // Arity gate: a bare TOP-LEVEL call passing `this` as an ARGUMENT must NOT be
        // hijacked into member form by a loose name match (isValidEntity live crash).
        assertContains(lua, "IsValidEntity(self)", message = "#166: top-level calls stay free:\n$lua")
        assertFalse(lua.contains("self:IsValidEntity"), "#166: no inapplicable member hijack:\n$lua")
        assertContains(lua, "CBaseEntity_tagged(self, \"hp:\")", message = "#166: sibling-extension calls route the free face:\n$lua")
    }

    @Test
    fun `issue 171 - indexed access through this inside an object routes through the operator`() {
        // pocket2 BattleListenerRegistry.opponentOf: `this[unit]?.opposingActive(unit)` emitted a
        // RAW bracket read on the object's own table (keys: byUnit/set/get/...), so the lookup was
        // nil forever and every entry passive received a nil opponent — silently. #160 fixed the
        // QUALIFIED receiver; the object's own `this` receiver was still unrouted.
        val lua =
            transpileSource(
                """
                class Host {
                    fun ping(): Int = 1
                }

                object Registry {
                    private var byId = mutableMapOf<Int, Host>()

                    operator fun set(id: Int, host: Host) { byId[id] = host }

                    operator fun get(id: Int): Host? = byId[id]

                    fun pingOf(id: Int): Int? = this[id]?.ping()
                }
                """,
            )
        assertContains(lua, "Registry.get(id)", message = "#171: `this[k]` calls the operator:\n$lua")
        assertFalse(lua.contains("Registry[id]"), "#171: no raw bracket read on the object table:\n$lua")
    }

    @Test
    fun `issue 172 - a when branch that renders as an and-or chain is parenthesized`() {
        // pocket2 PocketBattleImplV2.opposingActive: `when (unit.entityIndex) { active?.entityIndex
        // -> … }` emitted `id == self.left and self.left.id`. Lua binds `==` tighter than `and`, so
        // it compared the id NUMBER to the unit HANDLE — always false, no error, opposingActive nil
        // for every unit.
        val lua =
            transpileSource(
                """
                class Node(val id: Int)

                class Graph {
                    var left: Node? = null
                    var right: Node? = null

                    fun other(id: Int): Node? =
                        when (id) {
                            left?.id -> right
                            right?.id -> left
                            else -> null
                        }
                }
                """,
            )
        assertContains(lua, "id == (self.left and self.left.id)", message = "#172: guarded branch:\n$lua")
        assertContains(lua, "id == (self.right and self.right.id)", message = "#172: guarded elseif:\n$lua")
    }

    @Test
    fun `issue 173 - an extension property read through a safe call keeps its free face`() {
        // pocket2 ImposterPassive: `opponent?.asPocketUnit` emitted the RAW FIELD `__t0.asPocketUnit`
        // (nil at runtime) while the direct read `holder.asPocketUnit` correctly called the free
        // getter. The safe-call fallback and the temp-chain renderer both skipped the
        // extension-property routing the plain-dot fallback applies.
        val lua =
            transpileSource(
                """
                class Wire

                class Holder {
                    val label: String = "l"
                }

                val Any?.asWire: Wire? get() = this as? Wire

                val Holder.tag: String get() = "t"

                fun direct(a: Any): Wire? = a.asWire

                fun safe(a: Any?): Wire? = a?.asWire

                fun safeMember(h: Holder?): String? = h?.tag

                fun chained(h: Holder?): String? = h?.tag?.uppercase()
                """,
            )
        assertContains(lua, "return a and any_asWire(a)", message = "#173: safe read uses the free face:\n$lua")
        // The `Holder` line asserted the METHOD face until #247: a class receiver takes the free
        // face too, since a networked table carries no metatable to dispatch through. What #173 is
        // actually about survives unchanged — a safe read and a temp chain must reach the same
        // getter the direct read does, never degrade to a raw field.
        assertContains(lua, "return h ~= nil and Holder_tag(h) or nil", message = "#173: safe read uses the free face:\n$lua")
        assertFalse(lua.contains(".asWire"), "#173: no raw extension-property field read:\n$lua")
        assertFalse(lua.contains("__t0.tag"), "#173: no raw field read in the temp chain:\n$lua")
        assertFalse(lua.contains("h:tag"), "#173: a class receiver is not colon-dispatched:\n$lua")
    }

    @Test
    fun `issue 174 - a source-originated member keeps its own name over a same-named engine hook`() {
        // pocket2 MoxiePassive: `override fun onKill(attacker: BaseNPC)` (overriding the PROJECT's
        // PassiveBehavior.onKill) emitted as `OnKill` because ModifierLua declares an unrelated
        // @NativeName("OnKill") hook of the same name and arity. Every lowercase call site then hit
        // the empty base — dead code, no error. A source supertype that ORIGINATES the member
        // shadows the engine hook; a source supertype that itself OVERRIDES it keeps the rename.
        val lua =
            transpileSource(
                """
                interface OwnBehavior {
                    fun onKill(attacker: String) {}
                }

                abstract class BaseMod :
                    EngineHookFixture,
                    OwnBehavior {
                    override fun onCreated() {}
                }

                class Killer : BaseMod() {
                    override fun onKill(attacker: String) {}
                }

                class Spawner : BaseMod() {
                    override fun onCreated() {}
                }
                """,
            )
        assertContains(lua, "function Killer:onKill(attacker)", message = "#174: source-owned hook keeps its name:\n$lua")
        assertFalse(lua.contains("Killer:OnKill"), "#174: no engine-hook hijack:\n$lua")
        assertContains(lua, "function BaseMod:OnCreated()", message = "#174: a real engine override still renames:\n$lua")
        assertContains(lua, "function Spawner:OnCreated()", message = "#174: two-level engine override still renames:\n$lua")
    }

    @Test
    fun `issue 174 - source origination is decided by signature, level order and ctor properties`() {
        // Three ways the origination check answered wrongly, all independent of which member is
        // being emitted:
        //  (a) it matched by NAME only, so an unrelated source OVERLOAD of a different arity vetoed
        //      a genuine engine-hook rename — disagreeing with the arity-aware classpath lookup it
        //      guards;
        //  (b) it scanned class BODIES only, so `class Foo(override val bar: X)` was invisible and a
        //      ctor-property origination lost to the engine accessor;
        //  (c) it walked DEPTH-first, so the supertype LIST ORDER decided the verdict and a nearer
        //      engine hook lost to a deeper source declaration. A source `override` is a relay and
        //      the walk must continue THROUGH it to whatever it actually overrides.
        val lua =
            transpileSource(
                """
                interface WideBehavior {
                    fun onKill(attacker: String, weapon: String) {}
                }

                class Sniper :
                    EngineHookFixture,
                    WideBehavior {
                    override fun onKill(event: Any) {}
                }

                open class NamedBase(open val name: String)

                class NamedThing :
                    NamedBase("base"),
                    ModifierLuaFixture {
                    override val name: String get() = "thing"
                }

                interface DeepCreate {
                    fun onCreated() {}
                }

                interface OwnRelay : DeepCreate

                class Mixed :
                    EngineHookFixture,
                    OwnRelay {
                    override fun onCreated() {}
                }

                interface DeepOwn {
                    fun onKill(event: Any) {}
                }

                interface MidOwn :
                    DeepOwn,
                    EngineHookFixture {
                    override fun onKill(event: Any) {}
                }

                class Relayer : MidOwn {
                    override fun onKill(event: Any) {}
                }
                """,
            )
        // (a) a different-arity source overload is a DIFFERENT member and vetoes nothing.
        assertContains(lua, "function Sniper:OnKill(event)", message = "#174: arity-aware origination:\n$lua")
        assertFalse(lua.contains("Sniper:onKill(event)"), "#174: arity mismatch must not veto the rename:\n$lua")
        // The interface's own two-parameter default is a DIFFERENT member Sniper still has.
        assertContains(lua, "function Sniper:onKill(attacker, weapon)", message = "#174: the source default stays:\n$lua")
        // (b) NamedBase originates `name` as a CONSTRUCTOR property; the engine accessor must not win.
        assertContains(lua, "function NamedThing:getName()", message = "#174: ctor-property origination:\n$lua")
        assertFalse(lua.contains("NamedThing:GetName"), "#174: ctor-property origination shadows the accessor:\n$lua")
        // (c) the NEAREST level decides the definition: the engine hook is a DIRECT supertype, the
        //     source origination sits a level deeper behind OwnRelay — and answers through an alias,
        //     so a caller typed as DeepCreate still reaches the override.
        assertContains(lua, "function Mixed:OnCreated()", message = "#174: nearest level wins:\n$lua")
        assertFalse(lua.contains("function Mixed:onCreated()"), "#174: a deeper source origination cannot win:\n$lua")
        assertContains(
            lua,
            "function Mixed:onCreated(...) return self:OnCreated(...) end",
            message = "#174: the deeper root's name forwards to the definition:\n$lua",
        )
        // ...and a source `override` at a nearer level relays: the walk continues to the source origin,
        // which names the definition; the engine hook it also overrides forwards to it.
        assertContains(lua, "function Relayer:onKill(event)", message = "#174: source override is a relay:\n$lua")
        assertFalse(lua.contains("function Relayer:OnKill(event)"), "#174: relayed source origination still shadows:\n$lua")
        assertContains(
            lua,
            "function Relayer:OnKill(...) return self:onKill(...) end",
            message = "#174: the engine hook reaches the relayed override:\n$lua",
        )
    }

    @Test
    fun `issue 175 - marker interfaces are globals and implementors record their membership`() {
        // pocket2 SuppressesPassives / PiercesPassives: emitted as file-LOCALS below the function
        // reading them, and no class recorded implementing them — so `x is SuppressesPassives`
        // compared against a nil global and was false forever (Neutralizing Gas and Mold Breaker
        // were structurally dead).
        val lua =
            transpileSource(
                """
                interface Marker

                interface SubMarker : Marker

                open class Base

                class Marked :
                    Base(),
                    SubMarker

                fun check(b: Base): Boolean = b is Marker
                """,
            )
        assertContains(lua, "Marker = {}", message = "#175: the interface table is a global:\n$lua")
        assertFalse(lua.contains("local Marker = {}"), "#175: no file-local interface table:\n$lua")
        assertContains(lua, "Marker.__ktox_class_name = \"Marker\"", message = "#175: identity key:\n$lua")
        assertContains(
            lua,
            "Marked.__ktox_interfaces = {\"SubMarker\", \"Marker\"}",
            message = "#175: membership records the transitive interface closure:\n$lua",
        )
    }

    @Test
    fun `issue 192 - a MULTI-STATEMENT if-expression branch keeps its implicit return`() {
        // The compact `cond and a or b` ternary needs both branches to BE one expression. A
        // truthy THEN branch used to license the splice on its own, so a multi-statement ELSE
        // was inlined as a block whose tail is a bare statement with no `return` — not valid
        // lua at all, which is why this was a build failure rather than the silent-nil class.
        val lua =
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
        // PARSED, not pattern-matched: the bug was a syntax error, so the only assertion that
        // could actually have caught it is a lua front end.
        org.luaj.vm2.lib.jse.JsePlatform.standardGlobals().load(lua, "issue-192.lua")
        assertContains(lua, "local t = describe(x)", message = "#192: the leading statement survives:\n$lua")
        assertContains(lua, "(function()", message = "#192: a multi-statement branch takes the closure:\n$lua")
        // A single-expression pair still takes the compact form: the fix NARROWS the splice
        // rather than abandoning it.
        // An expression body returns from each branch now (core statementizes what a function answers), so the
        // ternary is asked for where it still renders: a local's initializer.
        val ternary = transpileSource("""fun pick(b: Boolean): String { val r = if (b) "yes" else "no"; return r }""")
        assertContains(
            ternary,
            "and \"yes\" or \"no\"",
            message = "#192: the ternary is kept where it is valid:\n$ternary",
        )
    }

    @Test
    fun `issue 242 - a NON-LOCAL return inside ANY lambda returns from the enclosing function`() {
        // #191 covered let/run/also; the same miscompile shipped through the COLLECTION functions:
        // `cards.forEach { if (…) return }` returned from the callback, the loop carried on, and the
        // enclosing function ran to its end as though the branch never fired — pocket2's armed
        // auto-buy disarmed itself instead of waiting for the player's gold. It was refused next, which
        // left valid Kotlin untranslatable; it now returns from the function.
        listOf("forEach", "map", "filter", "any").forEach { fn ->
            val lua =
                transpileSource(
                    """
                    fun firstBig(xs: List<Int>): Int {
                        xs.$fn { x ->
                            if (x > 10) return x
                            x < 0
                        }
                        return 0
                    }
                    """,
                )
            assertEquals("12", evalWith(lua, "firstBig({3, 12, 40})"), "#242: $fn returns from firstBig:\n$lua")
            assertEquals("0", evalWith(lua, "firstBig({3, 4})"), "#242: $fn falls through without a hit:\n$lua")
        }
        // A user's own inline function is no different.
        val inline =
            transpileSource(
                """
                inline fun withEach(xs: List<Int>, block: (Int) -> Unit) {
                    for (x in xs) block(x)
                }

                fun firstBig(xs: List<Int>): Int {
                    withEach(xs) { x ->
                        if (x > 10) return x
                    }
                    return 0
                }
                """,
            )
        assertEquals("40", evalWith(inline, "firstBig({3, 40, 12})"), "#242: a user inline function too:\n$inline")
        // The LABELLED form is closure-local — Kotlin's `continue` for a lambda.
        val labelled =
            transpileSource(
                """
                fun countBig(xs: List<Int>): Int {
                    var n = 0
                    xs.forEach { x ->
                        if (x <= 10) return@forEach
                        n += 1
                    }
                    return n
                }
                """,
            )
        assertEquals("2", evalWith(labelled, "countBig({3, 12, 40})"), "#242: the labelled form still counts:\n$labelled")
    }

    @Test
    fun `issue 191 - a NON-LOCAL return inside a scope lambda returns from the enclosing function`() {
        // Kotlin INLINES the scope functions, so a bare `return` there returns from the enclosing
        // FUNCTION. `weatherOf(move)?.let { if (!changes) return false }` once compiled clean, emitted a
        // return from the callback alone, and vetoed nothing; it was refused next, and now vetoes.
        val lua =
            transpileSource(
                """
                fun weatherOf(id: String): String? = if (id == "rain") "rain" else null

                fun usable(id: String): Boolean {
                    weatherOf(id)?.let { w ->
                        if (w == "rain") return false
                    }
                    return true
                }

                fun describe(id: String): String {
                    var out = "clear"
                    weatherOf(id)?.let { w ->
                        if (w == "") return@let
                        out = w
                    }
                    return out
                }
                """,
            )
        assertEquals("false", evalWith(lua, "usable(\"rain\")"), "#191: the return vetoes:\n$lua")
        assertEquals("true", evalWith(lua, "usable(\"sun\")"), "#191: no weather, no veto:\n$lua")
        // The LABELLED form is closure-local by Kotlin's own rules.
        assertEquals("rain", evalWith(lua, "describe(\"rain\")"), "#191: a labelled return keeps working:\n$lua")
    }

    @Test
    fun `issue 190 - a subclass records its BASE's interfaces too, not only its own`() {
        // The closure must span the SUPERCLASS chain, not just one level's own share.
        // `ktox_isinstance` can walk the class chain when it has one — but an ENGINE-created
        // handle reaches its class only through `__index` DISPATCH, which resolves
        // `__ktox_interfaces` to the NEAREST table carrying the key and shadows every inherited
        // list. So a subclass that added ONE interface of its own silently dropped its base's:
        // pocket2's `class Overcoat : FlagAbsorbPassive(), IgnoresWeatherChip` stopped absorbing
        // powder the moment the second interface was added, and nothing said so.
        val lua =
            transpileSource(
                """
                interface Absorbs

                interface Marks

                interface Chips

                abstract class Absorber : Absorbs, Marks

                class Coat :
                    Absorber(),
                    Chips
                """,
            )
        assertContains(
            lua,
            "Coat.__ktox_interfaces = {\"Absorbs\", \"Marks\", \"Chips\"}",
            message = "#190: the closure spans the superclass chain:\n$lua",
        )
    }

    @Test
    fun `issue 176 - as-safe to a source interface emits a real membership guard`() {
        // pocket2 PassiveModifier.accepts: `event as? UnitInteractionEvent ?: return true` reads
        // as a type guard but emitted a bare assignment, so EVERY event took the interaction
        // branch. `is` consults __ktox_interfaces (#175); `as?` silently did not.
        val lua =
            transpileSource(
                """
                interface Marker

                class Payload : Marker

                fun narrow(v: Any): Marker? = v as? Marker
                """,
            )
        assertContains(lua, "ktox_as_instance(v, Marker)", message = "#176: interface as? is guarded:\n$lua")
    }

    @Test
    fun `issue 177 - listOfNotNull lowers to the compacting factory, not a nil global`() {
        // pocket2 PocketBattleImplV2.deployUnits: `listOfNotNull(player, opponent)` emitted the
        // BARE name — a nil global call on the first switch-in of every battle. A table literal
        // is not the fix either: `{a, nil}` has an undefined length in lua.
        val lua =
            transpileSource(
                """
                fun entering(a: String?, b: String?): List<String> = listOfNotNull(a, b)
                """,
            )
        assertContains(lua, "ktox_listOfNotNull(a, b)", message = "#177: compacting factory:\n$lua")
    }

    @Test
    fun `issue 212 - listOfNotNull with a null-safe argument renders the factory in block positions too`() {
        // pocket2 Generic.spreadTargets, as #212 reported it: the call is the operand of a `return`
        // inside nested blocks of a block-bodied function, not an expression body.
        val lua =
            transpileSource(
                """
                class Aimed(val asPocketUnit: String?)

                class Events(val size: Int)

                fun spreadTargets(events: Events?, aimed: Aimed?): List<String> {
                    if (events == null) {
                        return listOfNotNull(aimed?.asPocketUnit)
                    }
                    return listOf("battle")
                }

                fun nested(events: Events?, aimed: Aimed?): List<String> {
                    if (events != null) {
                        if (events.size > 0) {
                            return listOfNotNull(aimed?.asPocketUnit)
                        }
                    }
                    return emptyList()
                }

                fun counted(aimed: Aimed?): Int {
                    val xs = listOfNotNull(aimed?.asPocketUnit)
                    return xs.size + listOfNotNull(aimed?.asPocketUnit).size
                }
                """,
            )
        assertFalse(Regex("""(?<![\w.])listOfNotNull\(""").containsMatchIn(lua), "#212: bare listOfNotNull is a nil global:$NL$lua")
        assertLoads(lua, "#212")
        val run = { expression: String ->
            try {
                evalWith(lua, expression)
            } catch (e: org.luaj.vm2.LuaError) {
                throw AssertionError("#212: `$expression` failed: ${e.message}$NL$lua", e)
            }
        }
        assertEquals(
            "1:pikachu",
            run("""#spreadTargets(nil, Aimed:new("pikachu")) .. ":" .. spreadTargets(nil, Aimed:new("pikachu"))[1]"""),
            "#212: the return inside the block answers a 1-element list",
        )
        assertEquals("0", run("""#nested(Events:new(1), Aimed:new(nil))"""), "#212: a nil chain compacts to empty")
        assertEquals("1", run("""#nested(Events:new(1), Aimed:new("x"))"""), "#212: two blocks down")
        assertEquals("2", run("""counted(Aimed:new("x"))"""), "#212: in expression positions")
        assertEquals("0", run("""counted(nil)"""), "#212: a nil receiver compacts to empty")
    }

    @Test
    fun `issue 212 - a stdlib bare call renders the same with ONE null-safe argument`() {
        // pocket2 Generic.spreadTargets: `listOfNotNull(aimed?.asPocketUnit)` — the SAME callee #177
        // pinned, one argument instead of two. A single `?.` argument takes the temp-chain branch,
        // which returned two hundred lines before every stdlib branch and spliced the raw source
        // name: `listOfNotNull(__t1)`, `listOf(__t1)`, `setOf(__t1)` — nil globals in every VM,
        // beside a correct `ktox_listOfNotNull(a, b)` from the identical callee at arity 2.
        val lua =
            transpileSource(
                """
                class Aimed(val asPocketUnit: String?)

                object Sizes {
                    fun measure(s: String?): Int = if (s == null) 0 else 1

                    fun of(aimed: Aimed?): Int = measure(aimed?.asPocketUnit)
                }

                fun spreadTargets(aimed: Aimed?): List<String> = listOfNotNull(aimed?.asPocketUnit)

                fun boxed(aimed: Aimed?): List<String?> = listOf(aimed?.asPocketUnit)

                fun distinct(aimed: Aimed?): Set<String?> = setOf(aimed?.asPocketUnit)

                fun fallback(aimed: Aimed?): List<String> = listOfNotNull(aimed?.asPocketUnit ?: "pichu")
                """,
            )
        assertContains(lua, "ktox_listOfNotNull(__t1)", message = "#212: the compacting factory:$NL$lua")
        assertFalse(lua.contains("return listOfNotNull("), "#212: bare listOfNotNull is a nil global:$NL$lua")
        // The renderings that are not a callee-name swap at all, so only running the SAME tail can
        // produce them: a list constructor is a table literal, a set is the dedupe factory.
        assertContains(lua, "return {__t1}", message = "#212: listOf is a table literal:$NL$lua")
        assertFalse(lua.contains("listOf(__t1)"), "#212: bare listOf is a nil global:$NL$lua")
        assertContains(lua, "return ktox_setOf({__t1})", message = "#212: setOf dedupes:$NL$lua")
        assertFalse(lua.contains("return setOf("), "#212: bare setOf is a nil global:$NL$lua")
        // An elvis default renders through the SAME renderer from its own arm — both were bare.
        val elseArm = """return ktox_listOfNotNull("pichu")"""
        assertContains(lua, elseArm, message = "#212: the else arm too:$NL$lua")
        // #217's half of the same question — who owns the callee — must still be answered here.
        assertContains(lua, "return Sizes.measure(__t1)", message = "#212: the object still owns it:$NL$lua")
        assertLoads(lua, "#212")
        val spread = """spreadTargets(Aimed:new("pikachu"))"""
        assertEquals(
            "1:pikachu",
            evalWith(lua, """#$spread .. ":" .. $spread[1]"""),
            "#212: the call answers a 1-element list instead of `attempt to call nil`",
        )
        assertEquals("0", evalWith(lua, "#spreadTargets(nil)"), "#212: a nil chain compacts to empty")
        assertEquals("pichu", evalWith(lua, "fallback(nil)[1]"), "#212: the default arm answers its default")
        assertEquals("1", evalWith(lua, "Sizes.of(Aimed:new(\"pikachu\"))"), "#212: the object call runs")
    }

    /** A plain `as` is a shape cast by design and must stay free of runtime checks. */
    @Test
    fun `issue 176 - unchecked as to an interface stays a type-only cast`() {
        val lua =
            transpileSource(
                """
                interface Marker

                fun narrow(v: Any): Marker = v as Marker
                """,
            )
        assertFalse(lua.contains("ktox_as_instance"), "#176: plain `as` adds no guard:\n$lua")
    }

    @Test
    fun `issue 179 - a data-file-declared seed type still types the whole inference chain`() {
        // pocket2 BattleCoordinator.startRound: `PVE_ROUNDS[round]?.let { … }`, where the map's VALUE
        // type (AITeamConfig) is declared in a @file:KtoxDataFile file. Those files were DELETED from
        // the K1 analysis module, so that class had no descriptor anywhere and EVERY type inferred
        // from it collapsed to null — by the tail of the chain the lambda parameter had no type, and
        // the extern-inherited `addNoDraw()` emitted lowercase (a nil method in-engine). A data file
        // is now a module MEMBER whose BODIES are skipped: the 10k-line table still costs nothing,
        // but the classes declared beside it keep their signatures.
        //
        // Only reproducible ACROSS FILES with a real `@file:KtoxDataFile` — a single-file fixture
        // types this chain fine.
        val lua =
            transpileMany(
                listOf(
                    "SeedData.kt" to
                        """
                        @file:com.isycat.ktox.annotations.KtoxDataFile

                        class SeedUnit(val id: String)

                        class SeedTeam(val units: List<SeedUnit>)

                        val SEED_ROUNDS: Map<Int, SeedTeam> = mapOf()
                        """,
                    "Test.kt" to
                        """
                        interface SeedPocketUnit : SameNameNPCPlus

                        class SeedBoard(val benchUnits: MutableList<SeedPocketUnit>)

                        fun spawn(u: SeedUnit): SeedPocketUnit = error(u.id)

                        fun startRound(round: Int) {
                            SEED_ROUNDS[round]?.let { team ->
                                team.units
                                    .map { u -> spawn(u) }
                                    .toMutableList()
                                    .let { SeedBoard(it) }
                                    .also { it.benchUnits.forEach { u -> u.removeSelf() } }
                            }
                        }
                        """,
                ),
                target = "Test.kt",
            )
        assertContains(lua, "u:RemoveSelf()", message = "#179: the chain's tail receiver is typed:\n$lua")
        assertFalse(lua.contains("u:removeSelf"), "#179: no unrenamed extern-inherited call:\n$lua")
    }

    @Test
    fun `issue 180 - an untypeable local receiver fails loudly and borrows no rename from imports`() {
        // The silent half of #179. With the receiver untyped, resolution fell through to a by-name
        // scan over the file's imports, so an UNRELATED imported type decided the emitted name — and
        // deleting an unused import flipped `AddNoDraw` back to `addNoDraw` in a real project. The
        // scan is gone; an untypeable VALUE receiver is now a hard error instead, because emitting
        // either spelling is a guess. `game.ImportBaitNPC` is the bait: it declares
        // @NativeName("Vanish") vanish(), the very name being called, and must lend nothing.
        fun source(imports: String) =
            """
            $imports
            fun run() {
                mysteryEach { u -> u.vanish() }
            }
            """

        val bare = assertFailsWith<KtoxUnsupportedException> { transpileSource(source("")) }
        val baited = assertFailsWith<KtoxUnsupportedException> { transpileSource(source("import game.ImportBaitNPC")) }
        assertContains(bare.message ?: "", "vanish", message = "#180: the failure names the member")
        assertContains(bare.message ?: "", "UNRESOLVED", message = "#180: the failure names the cause")
        assertContains(
            baited.message ?: "",
            "vanish",
            message = "#180: an unrelated import cannot rescue an untypeable receiver",
        )
    }

    @Test
    fun `issue 180 - a typed source receiver still renames its extern-inherited member`() {
        // The other direction of the same rule, in the same run: a member INHERITED from an extern,
        // called on a receiver typed as a SOURCE interface extending that extern, MUST rename — and
        // must do so from the RECEIVER's type, with no import scan involved.
        val lua =
            transpileSource(
                """
                interface TypedPocketUnit : SameNameNPCPlus

                fun hide(units: List<TypedPocketUnit>) {
                    units.forEach { u -> u.removeSelf() }
                }
                """,
            )
        assertContains(lua, "u:RemoveSelf()", message = "#180: extern-inherited call renames:\n$lua")
        assertFalse(lua.contains("u:removeSelf"), "#180: never the source name:\n$lua")
    }

    @Test
    fun `issue 181 - a disjunctive condition is parenthesized inside the and-or ternary`() {
        // pocket2 ThickFat/Reckless shape: `if (a || b) 0.5f else 1f` emitted
        // `a or b and 0.5 or 1`. Lua binds `and` tighter than `or`, so a true `a`
        // short-circuits the whole expression to the BOOLEAN true, and the caller's
        // `1 * true` throws "attempt to perform arithmetic on a boolean".
        val lua =
            transpileSource(
                """
                fun weakness(fire: Boolean, ice: Boolean): Float { val w = if (fire || ice) 0.5f else 1f; return w }
                """,
            )
        assertContains(
            lua,
            "(fire or ice) and 0.5 or 1",
            message = "#181: the disjunction must be parenthesized before the ternary's `and`:\n$lua",
        )
    }

    @Test
    fun `issue 181 - a conjunctive condition needs no extra parentheses`() {
        // The other half: `&&` shares lua `and`'s precedence and associativity, so the
        // compact form is already sound and must not grow noise.
        val lua =
            transpileSource(
                """
                fun technician(power: Float): Float { val t = if (power >= 1f && power <= 60f) 1.5f else 1f; return t }
                """,
            )
        assertContains(
            lua,
            // A Float literal is written as the value it IS, whole-valued ones included (LuaFloatPrecisionTest).
            "power >= 1.0 and power <= 60.0 and 1.5 or 1.0",
            message = "#181: a conjunction stays unparenthesized:\n$lua",
        )
    }

    @Test
    fun `issue 181 - an or already contained by parentheses adds none`() {
        // The rule is about the RENDERED lua, not the Kotlin shape: a disjunction that is
        // already bracketed cannot compete with the ternary's `and`, so it must not be
        // wrapped again — `(a or b) and c and 1.5 or 1` already groups correctly.
        val lua =
            transpileSource(
                """
                fun pinch(fire: Boolean, ice: Boolean, low: Boolean): Float {
                    val p = if ((fire || ice) && low) 1.5f else 1f
                    return p
                }
                """,
            )
        assertContains(
            lua,
            "(fire or ice) and low and 1.5 or 1",
            message = "#181: a contained `or` needs no second wrapper:\n$lua",
        )
    }

    @Test
    fun `issue 182 - a bare call on the implicit this renames its inherited extern member`() {
        // The lua direction of the JS regression: Kotlin's THIRD implicit-receiver shape — a bare
        // call inside a class that INHERITS the member from a classpath extern. It has no receiver
        // expression to type, so #180's deletion of the by-name import scan left it without a
        // rename route. Lua's emitter happened to carry its own inherited-name lookup and survived;
        // the decision now lives in the LOWERING, where both languages read it (#182).
        // `EngineHookFixture` is first in the supertype list and declares NO `removeSelf`: the rule
        // must weigh EVERY compiled supertype, not just the nearest one the walk reaches.
        val lua =
            transpileSource(
                """
                class Hider : EngineHookFixture, SameNameNPCPlus {
                    fun hide() {
                        removeSelf()
                    }
                }
                """,
            )
        assertContains(lua, "self:RemoveSelf()", message = "#182: extern-inherited bare call renames:\n$lua")
        assertFalse(lua.contains("removeSelf"), "#182: never the source name:\n$lua")
    }

    @Test
    fun `issue 182 - an object's bare call to its OWN member stays an object-qualified call`() {
        // The negative that keeps the rule narrow: with no classpath supertype there is no extern
        // root to resolve against, so a singleton's own member call keeps its source name AND its
        // object receiver — it must not be dragged onto an instance `self`.
        val lua =
            transpileSource(
                """
                object Bench {
                    fun clear() {}

                    fun reset() {
                        clear()
                    }
                }
                """,
            )
        assertContains(lua, "Bench.clear()", message = "#182: an object's own member call:\n$lua")
        assertFalse(lua.contains("self:clear()"), "#182: not rebound onto an instance receiver:\n$lua")
    }

    @Test
    fun `issue 184 - an extension keeps its free face through a safe call, function and property alike`() {
        // pocket2 PocketBoard: `u.valid?.findModifier(X::class)?.trigger()` emitted
        // `__t0:findModifier(PendingEvolutionModifier)` — a nil METHOD on the temp — while the 17
        // DIRECT call sites in the same build emitted `CDOTA_BaseNPC_findModifier(u, X)`. The
        // temp-chain renderer re-implemented call rendering and carried no extension routing at
        // all; #173 had delegated the PROPERTY step to the shared renderer and left the CALL step
        // with its private copy. All four cells are pinned because each is independently reachable.
        val lua =
            transpileSource(
                """
                import fixture.lib.FxBuff
                import fixture.lib.fxFindBuff
                import fixture.lib.fxValid

                class Board {
                    fun directFn(a: SameNameNPC): FxBuff? = a.fxFindBuff("evo")

                    fun directProp(b: SameNameNPC): SameNameNPC? = b.fxValid

                    fun safeProp(c: SameNameNPC?): SameNameNPC? = c?.fxValid

                    fun tick(u: SameNameNPC) {
                        u.fxValid?.fxFindBuff("evo")?.trigger()
                    }
                }
                """,
            )
        assertContains(
            lua,
            """SameNameNPC_fxFindBuff(a, "evo")""",
            message = "#184 (a) extension FUNCTION, direct:\n$lua",
        )
        assertContains(lua, "SameNameNPC_fxValid(b)", message = "#184 (c) extension PROPERTY, direct:\n$lua")
        assertContains(
            lua,
            "c ~= nil and SameNameNPC_fxValid(c) or nil",
            message = "#184 (d) extension PROPERTY, via ?.:\n$lua",
        )
        // (b) — the live shape. A MULTI-STEP chain is what reaches the temp-chain renderer; a
        // single-step `?.` on a plain name takes the flat path, which already routed correctly,
        // so a single-step pin would go green against the broken code.
        assertContains(
            lua,
            """SameNameNPC_fxFindBuff(__t0, "evo")""",
            message = "#184 (b) extension FUNCTION, via ?. in a temp chain:\n$lua",
        )
        assertFalse(lua.contains(":fxFindBuff("), "#184: never method dispatch on an extension:\n$lua")
        assertFalse(lua.contains(":fxValid(") || lua.contains(".fxValid"), "#184: no raw property face:\n$lua")
    }

    @Test
    fun `issue 185 - a bare implicit-this extension member binds the receiver, not a global`() {
        // pocket2 BattleQueueModifier: `val parent = serverParent ?: return` — ktox-dota-lib's
        // `val ModifierLua.serverParent`, read on Kotlin's implicit `this` from a subclass body.
        // It emitted the bare identifier, a nil GLOBAL in every VM, so the guard was ALWAYS taken
        // and `parent.modelScale = 1f` became dead code: every pokeball rendered at its Pokemon's
        // per-unit KV scale instead of the uniform 1. Ten sites in five files, all silent — the
        // #63/#180/#182 loudness mandate guards bare extern CALLS, not extension-member reads.
        val lua =
            transpileSource(
                """
                import fixture.lib.FxModifierBase
                import fixture.lib.fxServerParent
                import fixture.lib.fxTag

                class QueueModifier : FxModifierBase {
                    fun apply(): String {
                        val parent = fxServerParent ?: return ""
                        parent.removeSelf()
                        return fxTag("q")
                    }
                }
                """,
            )
        assertContains(
            lua,
            "FxModifierBase_fxServerParent(self)",
            message = "#185: the bare extension PROPERTY read binds `this`:\n$lua",
        )
        assertContains(
            lua,
            """FxModifierBase_fxTag(self, "q")""",
            message = "#185: the bare extension FUNCTION call binds `this`:\n$lua",
        )
        assertFalse(lua.contains("= fxServerParent"), "#185: never a bare nil global read:\n$lua")
        assertFalse(lua.contains("= fxTag(\"q\")"), "#185: never a bare nil global call:\n$lua")
    }

    @Test
    fun `issue 185 - a same-named top-level declaration keeps its own bare binding`() {
        // The narrowness negative: the rule may only claim a name nothing else in scope is naming.
        val lua =
            transpileSource(
                """
                import fixture.lib.FxModifierBase
                import fixture.lib.fxTag

                fun fxTag(prefix: String, times: Int): String = prefix.repeat(times)

                class Tagger : FxModifierBase {
                    fun tag(): String = fxTag("q", 2)
                }
                """,
            )
        assertContains(lua, """fxTag("q", 2)""", message = "#185: the top-level function keeps the call:\n$lua")
        assertFalse(lua.contains("FxModifierBase_fxTag"), "#185: no extension hijack:\n$lua")
    }

    @Test
    fun `issue 185 - an unbindable extension-only bare read fails loudly`() {
        // The loudness half. `Unrelated` has no classpath supertype, so the extension's receiver
        // cannot be bound — and nothing else declares the name. Emitting the bare identifier would
        // be a nil global, indistinguishable at runtime from a legitimate one, which is exactly how
        // this cost a live game session.
        val error =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    import fixture.lib.fxServerParent

                    class Unrelated {
                        fun read(): SameNameNPC? = fxServerParent
                    }
                    """,
                )
            }
        assertContains(error.message ?: "", "fxServerParent", message = "#185: names the offending read")
    }

    @Test
    fun `issue 187 - a bare call to a SAME-PACKAGE extern renames like an imported one`() {
        // ktox-dota-lib's own `Timers.think()` calling `ktoxTimersCall(cb)`
        // (`@NativeName("ktox_timers_call")`). The declaration moved from an imported types module
        // into Timers' OWN package, so the call site lost its import — and with it its rename. It
        // emitted the SOURCE name, a nil global, and the timer pump died on its first callback.
        // Nothing about a rename depends on an import statement: Kotlin resolves a same-package
        // top-level declaration without one, and so must ktox.
        val lua =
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
        assertContains(lua, "host_run(cb)", message = "#187: same-package extern renames:\n$lua")
        assertFalse(lua.contains("hostRun("), "#187: never the source name:\n$lua")
    }

    @Test
    fun `issue 189 - a bare implicit-this property READ inside an extension binds the receiver`() {
        // The READ half of #166, and the same failure mode as #185 one scope out: pocket2's
        // `val BaseNPC.activeWeather get() { val e = battleEvents ?: return null; ... }`, where
        // `battleEvents` is another extension on the same receiver, emitted a BARE global — nil
        // in every VM, indistinguishable from a legitimate global read, and the whole weather
        // system silently found no weather. A TOP-LEVEL extension property has no enclosing
        // class, which is why the owner-scoped rules never saw the case.
        val lua =
            transpileSource(
                """
                @NativeName("CBaseEntity")
                interface Ent {
                    @NativeName("GetHealth")
                    fun health(): Int
                }

                class Bus(val ready: Boolean)

                val Ent.bus: Bus? get() = if (health() > 0) Bus(true) else null

                val Ent.armed: Boolean
                    get() {
                        val b = bus ?: return false
                        return b.ready
                    }

                val Ent.hp: Int get() = health()

                // A MEMBER property of the receiver type, read bare from a sibling extension.
                class Holder(val slot: Int)

                val Holder.doubledSlot: Int get() = slot * 2
                """,
            )
        assertContains(lua, "CBaseEntity_bus(self)", message = "#189: the bare read binds the receiver:\n$lua")
        assertFalse(
            lua.contains("local b = bus"),
            "#189: never a receiverless global read:\n$lua",
        )
        assertContains(lua, "self.slot", message = "#189: a receiver MEMBER read qualifies too:\n$lua")
    }

    @Test
    fun `issue 189 - this inside a TOP-LEVEL extension types as the extension receiver`() {
        // The half the first fix missed, and the reason it must live in RECEIVER TYPING rather
        // than in the rewrite: qualifying the bare read to `this.<name>` is only half the job —
        // the receiver still has to be TYPED for the rename and free-face machinery to fire, and
        // a top-level extension has no owner class to fall back to. `this.valid` (ktox-dota-lib's
        // extension) rendered `self.valid`: a plain field read of a key the engine handle does
        // not have. A RENAMED member is the observable proxy for the same typing.
        val lua =
            transpileSource(
                """
                @NativeName("CBaseEntity")
                interface Ent {
                    @get:NativeName("GetName")
                    val label: String
                }

                val Ent.tag: String
                    get() {
                        val n = label
                        return n + "!"
                    }

                val Ent.tagExplicit: String
                    get() {
                        val n = this.label
                        return n + "!"
                    }
                """,
            )
        assertEquals(
            2,
            Regex("""local n = self:GetName\(\)""").findAll(lua).count(),
            "#189: bare and explicit `this.` must BOTH type the receiver and rename:\n$lua",
        )
        assertFalse(lua.contains("self.label"), "#189: never an unrenamed field read:\n$lua")
    }

    @Test
    fun `issue 189 - a top-level val of the same name keeps its own bare binding`() {
        // The other side of the gate: a bare name that is NOT a property of the extension
        // receiver is an ordinary top-level read and must stay one — hijacking it would have
        // broken `if (!isServer) return null` in every extension property in pocket2.
        val lua =
            transpileSource(
                """
                @NativeName("CBaseEntity")
                interface Ent {
                    @NativeName("GetHealth")
                    fun health(): Int
                }

                @get:NativeName("IsServer")
                val isServer: Boolean
                    external get

                val Ent.serverHp: Int
                    get() {
                        if (!isServer) return 0
                        return health()
                    }
                """,
            )
        assertContains(lua, "IsServer()", message = "#189: the top-level extern keeps its free form:\n$lua")
        assertFalse(lua.contains("self.isServer"), "#189: no hijack into member form:\n$lua")
        assertFalse(lua.contains("CBaseEntity_isServer"), "#189: no hijack into an extension face:\n$lua")
    }

    @Test
    fun `issue 195 - an enum companion constant is DEFINED on the enum table`() {
        // The companion walk matched functions only, so `Prestige.MAX` was a nil read at every
        // call site — and nil arithmetic dies a long way from the enum that caused it.
        val lua =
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
        assertContains(lua, "Prestige.MAX = ", message = "#195: the constant must be assigned: $lua")
        // After values(), which its initializer calls.
        assertTrue(
            lua.indexOf("function Prestige.values()") < lua.indexOf("Prestige.MAX = "),
            "#195: a static that reads values() must be assigned after it: $lua",
        )
    }

    @Test
    fun `issue 195 - an enum property in its body or its companion is kept, not dropped`() {
        // An entry is a bare wire string at runtime, so a body property with STORAGE is a table beside the enum, as a
        // constructor's is, and a computed property of the companion the accessor every read calls. Dropping either
        // silently is what shipped; both were refused after that.
        val stored =
            transpileSource(
                """
                enum class Prestige(val wire: String) {
                    DIAMOND("diamond"),
                    ;
                    val tier: Int = wire.length
                }

                fun tierOf(): Int = Prestige.DIAMOND.tier
                """,
            )
        assertEquals("7", evalWith(stored, "tierOf()"), "#195: a stored body property:\n$stored")
        val computed =
            transpileSource(
                """
                enum class Prestige(val wire: String) {
                    DIAMOND("diamond"),
                    ;
                    companion object {
                        val MAX: Int get() = values().size
                    }
                }

                fun most(): Int = Prestige.MAX
                """,
            )
        assertEquals("1", evalWith(computed, "most()"), "#195: a computed companion property:\n$computed")
    }

    @Test
    fun `issue 197 - a bare read of a CLASSPATH-INHERITED member binds the extension receiver`() {
        // `PocketUnit : BaseNPCCreature(jar)`: the source-supertype walk sees no `level`, and the
        // class lookup only ever looked at the receiver ITSELF, so nothing could see GetLevel. The
        // bare name emitted as a nil GLOBAL — valid lua that compared a number with nil at runtime.
        val lua =
            transpileSource(
                """
                @NativeName("CDOTA_BaseNPC")
                interface Ent {
                    @get:NativeName("GetLevel")
                    val level: Int
                }

                @NativeName("PocketUnit")
                interface Unit : Ent

                const val CAP = 50

                val Unit.atCap: Boolean
                    get() = level >= CAP
                """,
            )
        assertContains(lua, "self:GetLevel()", message = "#197: the inherited accessor must bind self: " + lua)
        assertFalse(
            Regex("""return level >=""").containsMatchIn(lua),
            "#197: never a bare global read of the receiver's member: " + lua,
        )
    }

    @Test
    fun `issue 199 - a local initialised by an if-EXPRESSION keeps its integer division`() {
        // producesInteger walks PSI shape and had no branching case, so the local's type was
        // unknown and Int/Int stayed a float divide — (3-1)/3 came out 0.666 instead of 0.
        val lua =
            transpileSource(
                """
                fun combinable(quantity: Int, built: Boolean): Int {
                    val spendable = if (built) quantity else quantity - 1
                    return spendable / 3
                }
                """,
            )
        assertContains(lua, "ktox_idiv(spendable, 3)", message = "#199: integer division survives the branch: " + lua)
        assertFalse(lua.contains("return spendable / 3"), "#199: never a float divide of two ints: " + lua)
    }

    @Test
    fun `issue 199 - a FLOAT branch still divides as a float`() {
        // The conservative half: one non-integer branch and the whole thing stays a plain divide,
        // so a float is never truncated by this.
        val lua =
            transpileSource(
                """
                fun ratio(quantity: Int, built: Boolean): Float {
                    val spendable = if (built) quantity.toFloat() else 1.5f
                    return spendable / 3
                }
                """,
            )
        assertFalse(lua.contains("ktox_idiv"), "#199: a float branch must not truncate: " + lua)
    }

    @Test
    fun `issue 202 - a list plus an ELEMENT appends it`() {
        // ktox_plus concatenates two ARRAYS; an element is usually a table too (an engine handle,
        // a class instance), which the lib read as a map and merged — appending nothing at all.
        val lua =
            transpileSource(
                """
                class Unit(val name: String)

                fun withLeader(rest: List<Unit>, leader: Unit): List<Unit> = rest + leader
                """,
            )
        assertContains(lua, "ktox_listAppend(rest, leader)", message = "#202: an element is APPENDED: " + lua)
    }

    @Test
    fun `issue 202 - a chained list plus stays a list concat`() {
        // `a + b + c` NESTS, so the outer `+`'s left operand is the inner `+` — an expression with
        // no resolvable type of its own, which left the outer one emitting lua arithmetic.
        val lua =
            transpileSource(
                """
                class Unit(val name: String)

                fun everyone(a: List<Unit>, b: List<Unit>, c: List<Unit>): List<Unit> = a + b + c
                """,
            )
        assertContains(lua, "ktox_plus(ktox_plus(a, b), c)", message = "#202: the chain stays a concat: " + lua)
    }

    @Test
    fun `issue 202 - a chained list plus an ELEMENT still appends`() {
        val lua =
            transpileSource(
                """
                class Unit(val name: String)

                fun everyone(a: List<Unit>, b: List<Unit>, leader: Unit): List<Unit> = a + b + leader
                """,
            )
        assertContains(
            lua,
            "ktox_listAppend(ktox_plus(a, b), leader)",
            message = "#202: an element after a chain is appended, not merged: " + lua,
        )
    }

    @Test
    fun `issue 201 - a when-branch whose value is an elvis over a null-safe chain keeps its value`() {
        // The chain desugars to a statement block, and the branch that was an EXPRESSION became a
        // `do ... end` followed by a bare `return` — so the whole `when` answered nil, and every
        // caller read that as "nothing".
        val lua =
            transpileSource(
                """
                class Unit(val name: String) {
                    fun alive(): Boolean = true
                }

                enum class Kind { ONE, TWO }

                fun pick(kind: Kind, chosen: Unit?, others: List<Unit>): Unit? =
                    when (kind) {
                        Kind.ONE -> chosen?.takeIf { it.alive() } ?: others.firstOrNull()
                        Kind.TWO -> others.firstOrNull()
                    }
                """,
            )
        assertFalse(
            Regex("""\n\s+return\s*\n""").containsMatchIn(lua),
            "#201: no branch may fall out with a bare return: " + lua,
        )
    }


    @Test
    fun `issue 200 - an enum ENTRY named after a stdlib call does not claim it`() {
        // An entry is a VALUE of its own enum and lives nowhere else, so `Kind.ANY` can be read
        // but `list.any {}` is never it — yet the entry claimed every same-named call in the
        // module and the stdlib lowering was skipped.
        val lua =
            transpileSource(
                """
                enum class MoveTarget { any, all, normal }

                fun anyAlive(flags: List<Boolean>): Boolean = flags.any { it }
                """,
            )
        assertContains(lua, "ktox_any(flags,", message = "#200: the stdlib lowering survives the entry: " + lua)
        assertFalse(lua.contains("flags:any("), "#200: never a method call on a lua table: " + lua)
    }

    @Test
    fun `issue 200 - a member named after a stdlib call does not claim a STRING receiver`() {
        // No user type can declare a member on String, so a String receiver settles it. One
        // `val isEmpty` anywhere in the module used to turn every `s.isEmpty()` into a method
        // call lua strings do not have.
        val lua =
            transpileSource(
                """
                class Targets(val units: List<String>) {
                    val isEmpty: Boolean get() = units.isEmpty()
                }

                fun blank(part: String): Boolean = part.isEmpty()
                """,
            )
        assertContains(lua, "ktox_isEmpty(part)", message = "#200: a String receiver stays stdlib: " + lua)
        assertFalse(lua.contains("part:isEmpty()"), "#200: never a method call on a lua string: " + lua)
    }


    @Test
    fun `issue 203 - removing a key through a null-safe chain still removes BY KEY`() {
        // `m.remove(key)` on a positively-typed Map lowers to ktox_removeKey. Through a
        // null-safe chain the receiver is the CALL, and its type was not being read: the
        // emitted ktox_remove scans the array part for an equal VALUE and silently no-ops,
        // so a side condition set on the field could never be taken back off it.
        val lua =
            transpileSource(
                """
                class Field {
                    private val mine = mutableMapOf<String, Int>()

                    private fun sideOf(name: String): MutableMap<String, Int>? =
                        if (name == "mine") mine else null

                    fun clear(name: String, key: String) {
                        sideOf(name)?.remove(key)
                    }
                }
                """,
            )
        assertContains(lua, "ktox_removeKey(", message = "#203: a map key removal must be keyed: " + lua)
    }

    @Test
    fun `issue 205 - a list plus a PARENTHESISED branch is still a concat`() {
        // The right operand is an if with no resolvable type of its own, so the `+` read as
        // list-plus-ELEMENT and nested the branch's whole list inside the result — a spread
        // move's own side then contained a table where a unit belonged.
        val lua =
            transpileSource(
                """
                class Unit(val name: String)

                fun side(others: List<Unit>, me: Unit, includeSelf: Boolean): List<Unit> =
                    others + (if (includeSelf) listOf(me) else emptyList())
                """,
            )
        assertContains(lua, "ktox_plus(", message = "#205: a branch of lists concatenates: " + lua)
    }

    @Test
    fun `issue 205 - a when whose branches are lists is a list`() {
        val lua =
            transpileSource(
                """
                class Unit(val name: String)

                fun side(others: List<Unit>, me: Unit, mode: Int): List<Unit> =
                    others + when (mode) {
                        0 -> listOf(me)
                        else -> emptyList()
                    }
                """,
            )
        assertContains(lua, "ktox_plus(", message = "#205: a when of lists concatenates: " + lua)
    }

    @Test
    fun `issue 206 - digit separators never reach the output`() {
        // `1_000_000` is a Kotlin readability convenience with no value; lua has no syntax for
        // it at all, so the literal was a parse error that took the whole emitted file with it.
        val lua =
            transpileSource(
                """
                const val BIG = -1_000_000
                const val WIDE = 1_234.5f

                fun both(): String = "" + BIG + WIDE
                """,
            )
        assertContains(lua, "-1000000", message = "#206: integer separators are stripped: " + lua)
        assertContains(lua, "1234.5", message = "#206: float separators are stripped: " + lua)
    }

    @Test
    fun `issue 207 - a named argument does not bind against another function of the same name`() {
        // Callee resolution used the SHORT name, and PSI puts the receiver on the parent -- so
        // `ParticleUtil.destroy(p, immediate = true)` resolved against a one-parameter
        // `Particle.destroy(immediate)` elsewhere in the module. Named arguments bind by INDEX
        // against the list that resolution returns, so `true` was written into slot 0 OVER the
        // particle and the call emitted as `destroy(true)`: the real argument silently gone.
        val lua =
            transpileSource(
                """
                class Particle {
                    fun destroy(immediate: Boolean) {}
                }

                object ParticleUtil {
                    fun destroy(particle: Int, immediate: Boolean = false) {}
                }

                fun tearDown(ids: List<Int>) {
                    ids.forEach { ParticleUtil.destroy(it, immediate = true) }
                }
                """,
            )
        assertContains(
            lua,
            "ParticleUtil.destroy(it, true)",
            message = "#207: the receiver decides which overload a named argument binds against: " + lua,
        )
    }

    @Test
    fun `issue 208 - an omitted trailing defaulted argument still reaches a native call`() {
        // A defaulted parameter is a Kotlin-source fiction that the call site drops. A transpiled
        // callee re-applies it in its own body; an EXTERN has no body, so the argument was simply
        // gone by the time the engine saw the call -- and the engine counts them
        // ("ApplyDataDrivenModifier called with 4 arguments - expected 5"). An omitted defaulted
        // slot in the MIDDLE was already preserved as a nil; only the trailing ones were dropped.
        val lua =
            transpileSource(
                """
                class Engine {
                    fun apply(caster: String, target: String, name: String, table: Any? = null) {}
                    fun span(a: String, b: Boolean = false, c: String = "") {}
                }

                fun cast(e: Engine) {
                    e.apply("me", "you", "buff")
                    e.span("x")
                }
                """,
            )
        assertContains(
            lua,
            """apply("me", "you", "buff", nil)""",
            message = "#208: a trailing defaulted slot must reach the callee as an explicit nil: " + lua,
        )
        assertContains(
            lua,
            """span("x", nil, nil)""",
            message = "#208: EVERY trailing defaulted slot is materialized, not just the last: " + lua,
        )
    }

    @Test
    fun `issue 208 - a trailing lambda is not pushed behind a padded nil`() {
        // The lambda owns the last parameter slot and is appended after the value arguments, so
        // padding must stop short of it -- otherwise the nil lands in front of the function.
        val lua =
            transpileSource(
                """
                fun schedule(delay: Float, repeats: Boolean = false, action: () -> Unit) {}

                fun go() {
                    schedule(1.0f) { }
                }
                """,
            )
        assertContains(lua, "schedule(1.0, nil, function", message = "#208: the lambda stays last: " + lua)
    }

    @Test
    fun `issue 200 - a collection reached through a MEMBER READ is still the stdlib's`() {
        // The two escapes that settled #200 are syntactic: a positively-typed local, or a
        // structural collection tell. A member READ has neither -- `resolved.units.isEmpty()` is
        // just a dot chain -- so it fell through to the name-global veto, and any same-named
        // member ANYWHERE in the module claimed it. pocket2 worked around it by binding a typed
        // local first, which is a workaround for the transpiler, not Kotlin anyone would write.
        val lua =
            transpileSource(
                """
                class ResolvedTargets(val units: List<String>, val names: List<String>)

                // The poisoners: same names, unrelated types, somewhere else in the module.
                class Bag {
                    fun isEmpty(): Boolean = true
                    fun any(): Boolean = true
                }

                fun check(resolved: ResolvedTargets): Boolean {
                    if (resolved.units.isEmpty()) return false
                    return resolved.names.any { it == "x" }
                }
                """,
            )
        assertContains(
            lua,
            "ktox_isEmpty(",
            message = "#200: a member-read collection still lowers isEmpty: " + lua,
        )
        assertContains(lua, "ktox_any(", message = "#200: and any {}: " + lua)
    }

    @Test
    fun `issue 200 - a member-read STRING is the stdlib's whatever shares the name`() {
        val lua =
            transpileSource(
                """
                class Holder(val label: String)

                class Other {
                    fun isEmpty(): Boolean = false
                }

                fun blank(h: Holder): Boolean = h.label.isEmpty()
                """,
            )
        assertContains(lua, "ktox_isEmpty(", message = "#200: String through a member read: " + lua)
    }

    @Test
    fun `issue 209 - a bare enum entries reads the enum's values table`() {
        // `entries` is the modern spelling of `values()` and resolves to a SYNTHETIC member, so
        // nothing in the name machinery had a declaration to find: inside the enum's own companion
        // it emitted a bare `entries` GLOBAL, and ktox_find iterated nil the first time fromWire
        // ran. `values()` in the identical position has been correct since #131.
        val lua =
            transpileSource(
                """
                enum class ItemRequirement(val wire: String) {
                    ANY("any"), NONE("none") ;

                    companion object {
                        fun fromWire(wire: String): ItemRequirement =
                            entries.find { it.wire == wire } ?: error("unknown " + wire)
                    }
                }
                """,
            )
        assertContains(
            lua,
            "ItemRequirement.values()",
            message = "#209: a bare entries must read the enum's values table: " + lua,
        )
        assertFalse(
            Regex("[^.\\w]entries[^\\w]").containsMatchIn(lua),
            "#209: no bare `entries` global may survive: " + lua,
        )
    }

    @Test
    fun `issue 209 - a QUALIFIED enum entries is the same code as values()`() {
        // The qualified face was WORSE than nil: `ItemRequirement.entries` routed through the map
        // helper, so ktox_entries swept the enum's own TABLE — the two entries plus the ordinal
        // sidecar, the ctor-property sidecar and the values FUNCTION, as records. The contract is
        // simply that the two spellings are one: whatever values() emits, entries emits.
        val lua =
            transpileSource(
                """
                enum class ItemRequirement(val wire: String) {
                    ANY("any"), NONE("none")
                }

                fun viaEntries(): List<String> = ItemRequirement.entries.map { it.wire }

                fun viaValues(): List<String> = ItemRequirement.values().map { it.wire }
                """,
            )
        assertFalse(
            lua.contains("ktox_entries("),
            "#209: the enum table must not be swept as a map: " + lua,
        )
        fun body(fn: String) = lua.substringAfter("function $fn()").substringBefore("\nend")
        assertEquals(
            body("viaValues"),
            body("viaEntries"),
            "#209: entries and values() must emit the same code: " + lua,
        )
    }

    @Test
    fun `issue 209 - a MAP's entries is untouched`() {
        // The guard that keeps the rewrite honest: `entries` is a real property on a real receiver
        // for every Map in the language, and only a receiver NAMING a source enum may be rerouted.
        val lua =
            transpileSource(
                """
                enum class Wire { A, B }

                fun labels(m: Map<String, Int>): List<String> = m.entries.map { it.key }
                """,
            )
        val body = lua.substringAfter("function labels(m)").substringBefore("\nend")
        assertContains(body, "ktox_entries(m)", message = "#209: a Map keeps its own entries: " + lua)
        assertFalse(body.contains("Wire"), "#209: no enum may be dragged in: " + lua)
    }

    @Test
    fun `issue 210 - an overloaded callee takes its parameters from the overload the call RESOLVES to`() {
        // Resolving a callee BY NAME cannot choose between overloads, and whichever one the module
        // index yielded owned the parameter list every later decision keyed on. The engine's
        // AddNewModifier(caster, ability, name, table) sits beside a KClass-typed extension of the
        // same name that declares no defaults at all, so the omitted trailing slot went unpadded
        // and the engine counted three arguments where it wanted four.
        val lua =
            transpileSource(
                """
                fun Engine.apply(caster: String?, ability: String?, name: Int, table: Any?) {}

                class Engine {
                    fun apply(caster: String? = null, ability: String? = null, name: String, table: Any? = null) {}
                }

                fun cast(e: Engine) {
                    e.apply("me", null, "buff")
                }
                """,
            )
        val body = lua.substringAfter("function cast(e)").substringBefore("\nend")
        assertContains(
            body,
            """apply("me", nil, "buff", nil)""",
            message = "#210: the defaults are the RESOLVED overload's: " + lua,
        )
    }

    @Test
    fun `issue 210 - a named argument binds against the overload that declares that name`() {
        // The worse face. The name matched no parameter of the wrongly-picked overload, so binding
        // fell back to POSITIONAL and the value landed in slot 0:
        // `addNewModifier(modifierName = "X")` emitted `AddNewModifier("X")`, the modifier's name
        // in the CASTER slot. Valid lua, entirely the wrong call, nothing anywhere to say so.
        val lua =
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
        val body = lua.substringAfter("function cast(e)").substringBefore("\nend")
        assertContains(
            body,
            """apply(nil, nil, "buff", nil)""",
            message = "#210: a named argument keeps the slot its own overload gives it: " + lua,
        )
    }

    @Test
    fun `issue 211 - an early return in a loop that also continues is loadable lua`() {
        // `continue` lowers to `goto continue` plus a `::continue::` label at the END of the loop
        // body. Lua requires `return` to be the last statement of its block, so an early return
        // beside a continue emitted the label BEHIND the return and the whole file stopped
        // loading: `unexpected symbol near '::'`.
        val lua =
            transpileSource(
                """
                fun megaEvolveOne(side: List<String>) {
                    for (unit in side) {
                        val mega = pick(unit) ?: continue
                        announce(unit, mega)
                        return
                    }
                }

                fun pick(unit: String): String? = null

                fun announce(unit: String, mega: String) {}
                """,
            )
        assertContains(
            lua,
            "do return end",
            message = "#211: the early return must be wrapped so the label can follow it: " + lua,
        )
        assertLoads(lua, "#211")
    }

    @Test
    fun `issue 211 - the wrapped return still carries its VALUE`() {
        val lua =
            transpileSource(
                """
                fun firstEven(xs: List<Int>): Int {
                    for (x in xs) {
                        if (x % 2 == 1) continue
                        return x
                    }
                    return -1
                }
                """,
            )
        assertContains(
            lua,
            "do return x end",
            message = "#211: the returned value survives the wrap: " + lua,
        )
        // The trailing return closes the FUNCTION body, not a labelled loop — it stays bare.
        assertContains(lua, NL + "    return -1" + NL, message = "#211: no churn outside the loop: " + lua)
        assertLoads(lua, "#211")
    }

    @Test
    fun `issue 211 - a while loop that continues wraps its early return too`() {
        val lua =
            transpileSource(
                """
                fun scan(xs: List<Int>): Int {
                    var i = 0
                    while (i < 10) {
                        i++
                        if (i == 3) continue
                        return i
                    }
                    return 0
                }
                """,
            )
        assertContains(lua, "do return i end", message = "#211: while loops carry the label too: " + lua)
        assertLoads(lua, "#211")
    }

    @Test
    fun `issue 211 - a return NOT beside a continue label is untouched`() {
        // The wrap is gated on the label actually being emitted: a loop with no continue, and a
        // return nested inside an `if` (which closes its own block first), both stay bare.
        val lua =
            transpileSource(
                """
                fun firstHit(xs: List<Int>): Int {
                    for (x in xs) {
                        return x
                    }
                    for (y in xs) {
                        if (y == 0) continue
                        if (y > 5) {
                            return y
                        }
                    }
                    return 0
                }
                """,
            )
        assertFalse("do return" in lua, "#211: nothing else gets wrapped: " + lua)
        assertLoads(lua, "#211")
    }

    @Test
    fun `issue 213 - a bound reference to a jar EXTENSION routes to its free face`() {
        // pocket2 PocketStatsModifier.wearPrestige: `badge.takeIf(parent::hasModifier)`, badge a
        // KClass. `hasModifier(KClass)` is ktox-dota-lib's EXTENSION beside the engine's STRING
        // member of the same name; a DIRECT call routes to the jar face (#100), but the BOUND
        // REFERENCE expansion took the member path and emitted a colon call on an npc handle that
        // has no such method. Silent — the takeIf just answered nil and the badge never came off.
        val lua =
            transpileSource(
                """
                import fixture.lib.markPocket
                import kotlin.reflect.KClass

                fun wear(u: SameNameNPC, badges: List<KClass<out Any>>) {
                    badges.forEach(u::markPocket)
                }
                """,
            )
        assertContains(
            lua,
            "SameNameNPC_markPocket(u, ...)",
            message = "#213: the reference must expand to the extension's FREE face: " + NL + lua,
        )
        assertFalse(
            "u:markPocket" in lua || "u:MarkPocket" in lua,
            "#213: a colon call lands on a member the handle does not have: " + NL + lua,
        )
        assertLoads(lua, "#213")
    }

    @Test
    fun `issue 213 - the UNBOUND face of the same reference routes free too`() {
        // The unbound face of the same collision. Re-pinned on #253's lowered shape: the
        // reference is an ordinary extension CALL on a synthesized receiver now, so the routing
        // runs off the receiver's DECLARED type and the `::class` gate off the argument's - both
        // written into the tree by the lowering, because the frontend cannot be asked about a
        // synthesized node.
        val lua =
            transpileSource(
                """
                import fixture.lib.markPocket
                import kotlin.reflect.KClass

                fun wearAll(pairs: List<SameNameNPC>, badge: KClass<out Any>) {
                    val f: (SameNameNPC, KClass<out Any>) -> Unit = SameNameNPC::markPocket
                    pairs.forEach { f(it, badge) }
                }
                """,
            )
        assertContains(
            lua,
            "SameNameNPC_markPocket(__ktox_r, __ktox_a0)",
            message = "#213: the unbound reference must route free as well: " + NL + lua,
        )
        assertFalse(
            "__ktox_r:markPocket" in lua || "__ktox_r:MarkPocket" in lua,
            "#213: member dispatch on an unbound extension reference: " + NL + lua,
        )
        assertLoads(lua, "#213")
    }

    /** The emitted file must LOAD under LuaJ — the same check `checkLuaOutput` runs on the build. */
    private fun assertLoads(
        lua: String,
        issue: String,
    ) {
        val file = File(tempDir, "loadcheck.lua").apply { writeText(lua) }
        val error = LuaOutputChecker.checkFile(file)
        assertTrue(error == null, "$issue: emitted lua must load, got `$error` in:$NL$lua")
    }

    @Test
    fun `issue 229 - a bare extension-property read binds a receiver whose chain exits BELOW the extension's type`() {
        // pocket2 #229: `val BaseNPC.battleEvents` read BARE inside `fun PocketUnit.alliesOnField()`,
        // where PocketUnit's supertype chain exits to the classpath at a SUBTYPE of the extension's
        // receiver. The matcher resolved the receiver-type NAME against the USE-SITE file's imports
        // -- which never mention it -- so the assignability leg saw no class and the read emitted
        // as a bare nil GLOBAL, receiverless in every VM.
        val lua =
            transpileTwo(
                "Bus.kt" to
                    """
                    import game.CompiledIndexedBeast

                    class EventBus {
                        fun turn(): Int = 1
                    }

                    val CompiledIndexedBeast.bus: EventBus? get() = null
                    """,
                "Use.kt" to
                    """
                    import game.CompiledIndexedCreature

                    interface Poke : CompiledIndexedCreature

                    fun Poke.turnOnBus(): Int = bus?.turn() ?: 0
                    """,
            )
        assertContains(lua, "CCompiledBeast_bus(self)", message = "#229: the bare read must bind the extension receiver: " + lua)
        assertFalse(
            Regex("""(?m)=\s*bus\b|\bbus\s+and\b""").containsMatchIn(lua),
            "#229: never a receiverless global read: " + lua,
        )
    }

    @Test
    fun `issue 230 - a bare implicit-this WRITE to a classpath-inherited property binds self`() {
        // The lua twin of the JS write hole: `enabled = amount != -1` inside a class extending a
        // COMPILED base that carries the property, with an unrelated source class also declaring
        // the name. Project-wide name resolution "finds" the decoy, which switched the
        // emission-side inherited-member leg (gated on resolving to NOTHING) off — the bare LHS
        // shipped as a silent lua GLOBAL write. The decision is core's: the lowering's bare-WRITE
        // qualification carries the classpath-inherited leg the bare READ has had since #197.
        val lua =
            transpileSource(
                """
                import game.CompiledWidget

                class ShopRow(var enabled: Boolean)

                class WidgetView : CompiledWidget() {
                    fun refresh(amount: Int) {
                        enabled = amount != -1
                        visible = amount != -1
                    }
                }
                """,
            )
        assertContains(lua, "self.enabled = ", message = "#230: the decoyed inherited write must bind self: " + NL + lua)
        // The decoy-free control: the shape that already qualified keeps working.
        assertContains(lua, "self.visible = ", message = "#230: the decoy-free write stays qualified: " + NL + lua)
        assertFalse(
            Regex("""(?m)^\s*(enabled|visible)\s*=""").containsMatchIn(lua),
            "#230: a bare LHS is a silent lua global write: " + NL + lua,
        )
        assertLoads(lua, "#230")
    }

    @Test
    fun `issue 243 - a bare implicit-this read of an is-prefixed inherited accessor binds self`() {
        // The lua twin of the JS hole pocket2 hit in a `panorama.schedule` callback. An `is`-prefixed
        // Boolean is the one property shape whose JVM accessors are not the capitalised name
        // (`val isValid` → getter `isValid()`, `var isTracked` → setter `setTracked()`), so the
        // classpath-inherited probes — which formed `getIsValid`/`isIsValid` and `setIsTracked` —
        // reported the property ABSENT and the reference shipped receiverless: a nil GLOBAL read and
        // a global write that never touches the instance. Asserted inside a lambda AND in plain
        // method position, because the lambda was never the discriminator. `title` is the control.
        val lua =
            transpileSource(
                """
                import game.CompiledWidget

                class TipView : CompiledWidget() {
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
            Regex("""not self:IsValid\(\)""").findAll(lua).count(),
            "#243: the is-prefixed inherited read must bind self in BOTH positions: " + NL + lua,
        )
        assertEquals(
            2,
            Regex("""self:SetTracked\(true\)""").findAll(lua).count(),
            "#243: the is-prefixed inherited write is a setter call on self: " + NL + lua,
        )
        // The control: an ordinary-named inherited accessor was never affected and stays qualified.
        assertEquals(
            2,
            Regex("""self:GetTitle\(\)""").findAll(lua).count(),
            "#243: the ordinary inherited read stays qualified: " + NL + lua,
        )
        assertFalse(
            Regex("""(?m)(^|[^:.\w])isValid\b""").containsMatchIn(lua),
            "#243: a bare isValid is a nil global read: " + NL + lua,
        )
        assertFalse(
            Regex("""(?m)^\s*isTracked\s*=""").containsMatchIn(lua),
            "#243: a bare LHS is a silent lua global write: " + NL + lua,
        )
        assertLoads(lua, "#243")
    }

    @Test
    fun `issue 246 - a 3-ary destructuring over a Triple unpacks the record positionally`() {
        // pocket2's shop diff: one chain destructuring the SAME Triple 1, 2 and 3 ways. The #147
        // rewrite was gated on the ENTRY COUNT ("3+ entries can never be a pair/entry record"), and
        // a Triple is three entries and IS the record — `Triple(a, b, c)` emits the same positional
        // literal `a to b` does. So the 1- and 2-ary destructurings stayed positional while the
        // 3-ary one dispatched componentN on it: in JS `component1 is not a function` on an array,
        // one card into the first refresh; here the synthesized `:component1()` failed the BUILD on
        // the unlowered-member guard. The gate is the element TYPE now, not how many components the
        // author happened to write.
        val lua =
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
        // The element's local is the lambda's parameter (the runtime library's forEach takes the lambda) or the loop's.
        for ((name, slot) in listOf("index" to 1, "newOffer" to 2, "oldOffer" to 3)) {
            assertTrue(
                Regex("local $name = __ktox_[a-z]\\[$slot\\]").containsMatchIn(lua),
                "#246: entry $slot is a record read:$NL$lua",
            )
        }
        assertFalse(
            lua.contains("component1"),
            "#246: a Triple carries no componentN method: " + NL + lua,
        )
        assertLoads(lua, "#246")
    }

    @Test
    fun `issue 246 - a 3-ary destructuring over a componentN CLASS still dispatches componentN`() {
        // The other side of the same gate, and the shape #147 was reported for (pocket2's AiMoveOption
        // declares operator component1..3): a class instance is not a record, so its entries must read
        // through the methods it declares. A type-blind gate that answered "positional" here would
        // index `[1]` into a class table — nil, no error, and every AI score silently zero.
        val lua =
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
        assertContains(lua, "local power = __ktox_d:component2()", message = "#246: class entries dispatch:$NL$lua")
        assertContains(lua, "local speed = __ktox_d:component3()", message = "#246: class entries dispatch:$NL$lua")
        assertFalse(
            lua.contains("__ktox_e[1]"),
            "#246: a class instance must not be unpacked positionally: " + NL + lua,
        )
        assertLoads(lua, "#246")
    }

    @Test
    fun `issue 247 - an extension on a source class emits the free face, never a metatable method`() {
        // pocket2's shop, found in game: `val ShopItem.asOffer` on a class the program declares
        // emitted `function ShopItem:asOffer()` — a method on the class table, which only a value
        // carrying that metatable can reach. Every value it is called on came off the WIRE: a plain
        // table built by the engine's event layer, never by `ShopItem:new`. The call found no
        // method, and in lua that is a nil-index error deep inside a handler; in the JS twin it was
        // a silent `undefined`. The extension FUNCTION half is the same hole, and had no prior art
        // in pocket2 at all, which is why nothing caught either.
        val lua =
            transpileSource(
                """
                open class ShopItem(var enabled: Boolean) {
                    val label: String
                        get() = "slot"
                }

                open class GenericShopOffer(enabled: Boolean, val offerId: String, val unitId: String) : ShopItem(enabled)

                val ShopItem.asOffer: GenericShopOffer?
                    get() = (this as GenericShopOffer?).takeIf { !it?.offerId.isNullOrEmpty() }

                fun ShopItem.describe(prefix: String): String = prefix + enabled

                fun report(item: ShopItem): String {
                    return item.describe("p") + (item.asOffer?.unitId ?: "") + item.label
                }
                """,
            )
        // The PROPERTY: declaration and read both go through the free face.
        assertContains(lua, "function ShopItem_asOffer(self)", message = "#247: the getter takes the receiver:$NL$lua")
        assertContains(lua, "ShopItem_asOffer(item)", message = "#247: the read calls the getter:$NL$lua")
        assertFalse(lua.contains("ShopItem:asOffer"), "#247: no metatable method:$NL$lua")
        assertFalse(lua.contains("item.asOffer"), "#247: no raw field read:$NL$lua")
        // The FUNCTION: the same hole, the same fix.
        assertContains(
            lua,
            "function ShopItem_describe(self, prefix)",
            message = "#247: the function takes the receiver:$NL$lua",
        )
        assertContains(lua, "ShopItem_describe(item, \"p\")", message = "#247: the call passes the receiver:$NL$lua")
        assertFalse(lua.contains("item:describe"), "#247: no colon dispatch on a wire table:$NL$lua")
        // The MEMBER control: a real member accessor stays a method ON the class. Only extensions move.
        assertContains(lua, "function ShopItem:getLabel()", message = "#247: the member keeps its accessor:$NL$lua")
        assertContains(lua, "item:getLabel()", message = "#247: the member read stays colon dispatch:$NL$lua")
        assertFalse(lua.contains("ShopItem_label"), "#247: a member must not move to a free face:$NL$lua")
        assertLoads(lua, "#247")
    }

    @Test
    fun `issue 247 - a BOOLEAN extension property read through a safe call keeps a false result`() {
        // The free face's null guard is `recv ~= nil and call or nil`, which turns a `false` result
        // into nil — #247 routed every class-receiver extension property into that guard, so a
        // Boolean one would have started answering nil for false the moment it was read through
        // `?.`. Boolean-typed reads take the false-preserving helper instead.
        val lua =
            transpileSource(
                """
                class Slot(val enabled: Boolean)

                val Slot.usable: Boolean get() = enabled

                fun check(s: Slot?): Boolean? = s?.usable
                """,
            )
        assertContains(
            lua,
            "ktox_safe_result(s, function() return Slot_usable(s) end)",
            message = "#247: a false result survives the safe read:$NL$lua",
        )
        assertLoads(lua, "#247")
    }
    // ── #248: data-class members, destructuring routing and structural `==` ──────────────────

    /** Loads emitted [lua] under LuaJ and answers `tostring(<expr>)`, with `require` stubbed out. */
    private fun evalWith(
        lua: String,
        expr: String,
    ): String {
        val globals = JsePlatform.standardGlobals()
        // BOTH runtime libs, so a missing global can never be mistaken for the defect under test: the
        // numeric surface (#238's coerce family) lowers to `ktox_math.*`, which is the second file.
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted file opens with `require("ktox-lib")`; the lib is already in these globals, and
        // LuaJ's package path cannot find it by name.
        LuaTestRuntime.installRequire(globals)
        globals.load(lua, "emitted.lua").call()
        return globals.load("return tostring($expr)", "check.lua").call().tojstring()
    }

    @Test
    fun `issue 248 - a data class destructures at EVERY arity, in the lambda form and the statement form`() {
        // The build FAILED on this. `component1`/`component2` are registered in MAP_MEMBERS (the
        // Map.Entry components), and the destructuring lowering's synthesized receiver has no
        // resolvable type — so the call was classified stdlib-eligible and the unlowered-member guard
        // threw "'component1' has no lua lowering". `component3` is in no registry, so the SAME
        // destructuring compiled at arity 3 and failed at 1 and 2.
        val lua =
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
        // The LAMBDA form: a class instance carries the methods, so every arity dispatches them.
        assertContains(lua, "local a = __ktox_d:component1()", message = "#248: lambda arity 1:$NL$lua")
        assertContains(lua, "local b = __ktox_d:component2()", message = "#248: lambda arity 2:$NL$lua")
        assertContains(lua, "local c = __ktox_d:component3()", message = "#248: lambda arity 3:$NL$lua")
        // The STATEMENT form, which was positional whatever the type — `__ktox_d[1]` off an instance
        // is nil, with no error anywhere.
        assertContains(lua, "local __ktox_d1 = r", message = "#248: statement binds the value once:$NL$lua")
        assertContains(lua, "local a = __ktox_d1:component1()", message = "#248: statement arity 1:$NL$lua")
        assertContains(lua, "local c = __ktox_d1:component3()", message = "#248: statement arity 3:$NL$lua")
        // The FOR-LOOP form, positional for the same reason.
        assertContains(lua, "for _, __ktox_d in ipairs(rows) do", message = "#248: loop binds the element:$NL$lua")
        // Two statement destructurings in ONE block get DISTINCT temps. In lua a repeated `local`
        // merely shadows, but the same lowering in JS makes `const __ktox_d` a hard redeclaration
        // SyntaxError, so the numbering is the shared contract.
        assertContains(lua, "local __ktox_d2 = r", message = "#248: first temp in the block:$NL$lua")
        assertContains(lua, "local __ktox_d3 = s", message = "#248: second temp in the block:$NL$lua")
        assertLoads(lua, "#248")
    }

    @Test
    fun `issue 248 - every stdlib record still destructures POSITIONALLY, in both forms`() {
        // The routing control for #147/#246, extended to the statement form: a Pair, a Triple, a
        // Map.Entry, an IndexedValue and a List are all arrays/tables in this backend and carry NO
        // componentN method, so every one of them must stay an index read. This is the assertion that
        // stops the class fix from being applied one type too wide.
        val lua =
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
        assertFalse(
            lua.contains("component1"),
            "#248: no stdlib record carries a componentN method:$NL$lua",
        )
        // Pair / Triple / IndexedValue / List: 1-based index reads off the record.
        assertContains(lua, "local a = __ktox_e[1]", message = "#248: the pair lambda reads by index:$NL$lua")
        assertContains(lua, "local __ktox_d = p", message = "#248: the pair statement binds once:$NL$lua")
        assertContains(lua, "local i = __ktox_d[1]", message = "#248: IndexedValue reads by index:$NL$lua")
        // Map.Entry: the (k, v) helper and the pairs walk — the entry never becomes an object.
        assertContains(lua, "for k, v in ktox_mpairs(m) do", message = "#248: the entry loop walks the ordered map:$NL$lua")
        assertContains(lua, "ktox_mapForEach(m, function(k, v)", message = "#248: the entry callback:$NL$lua")
        assertLoads(lua, "#248")
    }

    @Test
    fun `issue 248 - a class DECLARING operator componentN dispatches its own methods, in both forms`() {
        val lua =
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
        assertContains(lua, "local n = __ktox_d:component1()", message = "#248: declared componentN, lambda:$NL$lua")
        assertContains(
            lua,
            "local n = __ktox_d1:component1()",
            message = "#248: declared componentN, statement:$NL$lua",
        )
        assertFalse(lua.contains("__ktox_d1[1]"), "#248: an instance must not be unpacked positionally:$NL$lua")
        assertLoads(lua, "#248")
    }

    @Test
    fun `issue 248 - an EXPLICIT componentN is a member call on a record and a build failure on an untyped receiver`() {
        // The mid-chain spelling of the same fork, and the arity-consistency proof. A data class's
        // componentN is SYNTHESIZED, so no source declaration claims the name — which is exactly why
        // the guard used to reject `row.component1()` while compiling `row.component3()`.
        val lua =
            transpileSource(
                """
                data class Row3(val a: Int, val b: Int, val c: Int)

                fun onRecord(r: Row3): Int = r.component1() + r.component2() + r.component3()

                fun onEntry(e: Map.Entry<String, Int>): Int = e.component1().length + e.component2()
                """,
            )
        assertContains(
            lua,
            "return ktox_wrap32(ktox_wrap32(r:component1() + r:component2()) + r:component3())",
            message = "#248: a declared record's componentN is a member call:$NL$lua",
        )
        assertContains(lua, "return ktox_wrap32(#(e[1]) + e[2])", message = "#248: an entry's componentN is an index read:$NL$lua")
        assertLoads(lua, "#248")
        // An UNTYPED receiver is neither shape, and the guard must say so at EVERY arity — arity 3 used
        // to emit `v:component3()`, a nil method the first time it runs.
        for (arity in 1..3) {
            val failure =
                assertFailsWith<KtoxUnsupportedException> {
                    transpileSource("fun f(v: NotDeclaredAnywhere): Int = v.component$arity()")
                }
            assertContains(
                failure.message ?: "",
                "'component$arity' has no lua lowering",
                message = "#248: arity $arity must be rejected like the others",
            )
        }
    }

    @Test
    fun `issue 248 - == on a data class compares by VALUE, including a value that never met the constructor`() {
        // pocket2's shop diff compares a wire snapshot against the previous one. A raw `==` on two
        // tables is table IDENTITY, so every refresh looked changed; and `__eq` cannot save it — a wire
        // record has no metatable at all, and under 5.1 `__eq` is only consulted when BOTH operands
        // carry the same handler. Hence a FREE comparer named by the static type.
        val lua =
            transpileSource(
                """
                data class Offer(val id: Int, val prices: List<Int>, val nested: Offer?)

                fun same(a: Offer, b: Offer): Boolean = a == b
                fun different(a: Offer, b: Offer): Boolean = a != b
                """,
            )
        assertContains(lua, "return Offer.__ktox_eq(a, b)", message = "#248: `==` routes to the comparer:$NL$lua")
        assertContains(lua, "return not Offer.__ktox_eq(a, b)", message = "#248: `!=` negates it:$NL$lua")
        // A non-nullable scalar field keeps lua's own `==`; a list and a nested record go through the
        // comparer, so the compare is DEEP through both.
        assertContains(
            lua,
            "return self.id == other.id and Offer.__ktox_deep(self.prices, other.prices) and " +
                "Offer.__ktox_deep(self.nested, other.nested)",
            message = "#248: the field rule:$NL$lua",
        )
        assertFalse(lua.contains("function Offer:__ktox_eq"), "#248: the comparer is not a method:$NL$lua")
        assertLoads(lua, "#248")

        // And the RUNTIME contract, which is the whole point of the shape.
        val constructed = "Offer:new(1, {10, 20}, nil)"
        val wire = """{id = 1, prices = {[1] = 10, [2] = 20}}"""
        assertEquals(
            "true",
            evalWith(lua, "same($constructed, Offer:new(1, {10, 20}, nil))"),
            "#248: two equal constructed records are equal",
        )
        assertEquals(
            "true",
            evalWith(lua, "same($wire, {id = 1, prices = {[1] = 10, [2] = 20}})"),
            "#248: two equal WIRE records — no metatable, no methods — are equal",
        )
        assertEquals(
            "false",
            evalWith(lua, "same($wire, {id = 1, prices = {[1] = 10, [2] = 99}})"),
            "#248: a differing nested list is NOT equal (the compare is deep)",
        )
        assertEquals(
            "false",
            evalWith(lua, "same($constructed, Offer:new(2, {10, 20}, nil))"),
            "#248: a differing scalar field is not equal",
        )
        assertEquals(
            "true",
            evalWith(lua, "same(nil, nil)"),
            "#248: two nils are equal, as Kotlin's `null == null` is",
        )
        assertEquals(
            "false",
            evalWith(lua, "same(nil, $constructed)"),
            "#248: one nil side is not equal",
        )
        assertEquals(
            "true",
            evalWith(
                lua,
                "same(Offer:new(1, {10}, Offer:new(2, {}, nil)), Offer:new(1, {10}, Offer:new(2, {}, nil)))",
            ),
            "#248: a nested RECORD field compares structurally",
        )
    }

    @Test
    fun `issue 248 - a hand-written equals decides ==, and a plain class keeps identity`() {
        // The two controls. A class overriding `equals` is the same fact as a data class seen from the
        // other side, so it routes the same way; a class with NEITHER has identity semantics in Kotlin
        // too, and must keep the raw `==` — deep-comparing an engine handle field by field would call
        // two DIFFERENT handles equal.
        val lua =
            transpileSource(
                """
                class Handmade(val id: Int) {
                    override fun equals(other: Any?): Boolean = other is Handmade && other.id == id
                    override fun hashCode(): Int = id
                }

                class Plain(val id: Int)

                fun handmade(a: Handmade, b: Handmade): Boolean = a == b
                fun plain(a: Plain, b: Plain): Boolean = a == b
                fun ints(a: Int, b: Int): Boolean = a == b
                """,
            )
        assertContains(lua, "return Handmade.__ktox_eq(a, b)", message = "#248: an override routes too:$NL$lua")
        assertContains(lua, "Handmade.__ktox_eq = function(a, b)", message = "#248: the comparer is emitted:$NL$lua")
        assertFalse(lua.contains("Plain.__ktox_eq"), "#248: a plain class emits no comparer:$NL$lua")
        assertLoads(lua, "#248")
        val plainBody = lua.substringAfter("function plain(a, b)").substringBefore("end")
        assertContains(plainBody, "return a == b", false, "#248: a plain class keeps identity:$NL$lua")
        val intsBody = lua.substringAfter("function ints(a, b)").substringBefore("end")
        assertContains(intsBody, "return a == b", false, "#248: two scalars keep the raw operator:$NL$lua")
        assertEquals(
            "true",
            evalWith(lua, "handmade(Handmade:new(7), Handmade:new(7))"),
            "#248: the hand-written equals decides",
        )
        assertEquals(
            "false",
            evalWith(lua, "handmade(Handmade:new(7), Handmade:new(8))"),
            "#248: and it decides both ways",
        )
        assertEquals(
            "false",
            evalWith(lua, "plain(Plain:new(7), Plain:new(7))"),
            "#248: a plain class is identity, unchanged",
        )
    }
    // ── #238: the coercion family and the range operators on EVERY call path ─────────────────

    @Test
    fun `issue 238 - the coerce family lowers on the direct, flat-safe and temp-chain paths`() {
        // The reported shape is the TEMP CHAIN: `args.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(1)`
        // emitted `__t1:coerceAtLeast(1)` — indexing a number, thrown the moment a player passed the
        // argument. `toIntOrNull` in the same chain lowered correctly, so only the coercion was
        // missing, and only on the paths the DIRECT dot form does not take.
        val lua =
            transpileSource(
                """
                fun direct(x: Int): Int = x.coerceAtLeast(1)

                fun flat(x: Int?): Int? = x?.coerceAtLeast(1)

                fun flatIn(s: String): Int? = s.toIntOrNull()?.coerceIn(1, 9)

                fun chain(args: List<String>): Int? = args.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(1)
                """,
            )
        assertLoads(lua, "#238")
        assertFalse(lua.contains(":coerceAtLeast"), "#238: a colon call on a number:$NL$lua")
        assertFalse(lua.contains(":coerceIn"), "#238: a colon call on a number:$NL$lua")
        assertEquals("1", evalWith(lua, "direct(-4)"), "#238: the direct path clamps")
        assertEquals("1", evalWith(lua, "flat(-4)"), "#238: the flat safe path clamps")
        assertEquals("nil", evalWith(lua, "flat(nil)"), "#238: and still answers nil for nil")
        assertEquals("9", evalWith(lua, "flatIn(\"99\")"), "#238: the flat safe path clamps both ends")
        assertEquals(
            "9",
            evalWith(lua, "chain({\"a\", \"b\", \"9\"})"),
            "#238: the temp chain clamps on the present branch",
        )
        assertEquals("nil", evalWith(lua, "chain({\"a\"})"), "#238: and answers nil on the absent one")
    }

    @Test
    fun `issue 238 - coerceIn over a literal RANGE clamps to both bounds`() {
        // The `coerceIn(range)` overload was unlowered: the RANGE landed in the LOW-BOUND slot
        // (`ktox_math.clamp(x, ktox_range(1, 9))`), which raises "expected number bounds" in lua and
        // answered NaN in JS. Core unpacks the literal range — it holds the PSI — and both bounds
        // arrive as numbers.
        val lua =
            transpileSource(
                """
                fun closed(x: Int): Int = x.coerceIn(1..9)

                fun halfOpen(x: Int): Int = x.coerceIn(0 until 10)

                fun safely(x: Int?): Int? = x?.coerceIn(1..9)
                """,
            )
        assertLoads(lua, "#238")
        assertContains(lua, "ktox_math.clamp(x, 1, 9)", message = "#238: both bounds are numbers:$NL$lua")
        assertEquals("9", evalWith(lua, "closed(99)"), "#238: clamped to the high bound")
        assertEquals("1", evalWith(lua, "closed(-5)"), "#238: clamped to the low bound")
        assertEquals("9", evalWith(lua, "halfOpen(99)"), "#238: an exclusive high bound is one less")
        assertEquals("5", evalWith(lua, "halfOpen(5)"), "#238: an in-range value passes through")
        // The unpacking happens in the LOWERING, so the safe path renders the same two bounds.
        assertEquals("9", evalWith(lua, "safely(99)"), "#238: the safe path clamps to the range too")
        assertEquals("nil", evalWith(lua, "safely(nil)"), "#238: and still answers nil for nil")
    }

    @Test
    fun `issue 238 - a user's OWN coerce and step are not hijacked by the range lowerings`() {
        // The control for both vetoes. `coerceAtLeast` and `step` are ordinary names a user may
        // declare, and a declaration that claims one for its own receiver must keep its own call —
        // neither routed to a math op nor refused as a stepped range.
        val lua =
            transpileSource(
                """
                class Grid(val w: Int)

                fun Grid.coerceAtLeast(other: String): String = other + w

                infix fun Grid.step(n: Int): Int = w * n

                fun label(g: Grid): String = g.coerceAtLeast("x")

                fun scaled(g: Grid): Int = g step 2
                """,
            )
        assertLoads(lua, "#238")
        assertFalse(lua.contains("ktox_math"), "#238: a user's coerceAtLeast is not the math op:$NL$lua")
        assertEquals("x3", evalWith(lua, "label(Grid:new(3))"), "#238: the user's own function runs")
        assertEquals("6", evalWith(lua, "scaled(Grid:new(3))"), "#238: the user's own infix runs")
    }

    @Test
    fun `issue 238 - a NON-NUMERIC Comparable coerce is rejected, not routed to a math op`() {
        // `s.coerceAtLeast("b")` is legal Kotlin on any Comparable, and both backends routed it to
        // their MATH max: lua raised "expected number, got string" and JS answered NaN — a silent
        // wrong value. No target has a generic comparison clamp, so the shape is refused by name.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource("""fun pick(s: String): String = s.coerceAtLeast("b")""")
            }
        assertContains(failure.message ?: "", "coerceAtLeast", false, "#238: the message names the call")
        assertContains(failure.message ?: "", "Test.kt", false, "#238: the message names the file")
    }

    @Test
    fun `issue 238 - coerceIn over a NON-LITERAL range is rejected`() {
        // Only a range the lowering can SEE can be unpacked. A range VALUE would have to be indexed
        // at runtime; the unlowered emission passed it as the low bound instead.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource("fun clampTo(x: Int, r: IntRange): Int = x.coerceIn(r)")
            }
        assertContains(failure.message ?: "", "coerceIn", false, "#238: the message names the call")
    }

    @Test
    fun `issue 238 - the CALL spelling of until, downTo and rangeTo is the infix spelling`() {
        // `0.until(n)` is the same function as `0 until n`, and only the infix form was lowered: the
        // call form emitted `0:until(n)` — and `until` is a lua KEYWORD, so the emitted FILE did not
        // even parse. Core normalizes the spelling, so both faces reach one lowering.
        val lua =
            transpileSource(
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
            )
        assertLoads(lua, "#238")
        assertFalse(lua.contains(":until("), "#238: `until` is a lua keyword, never a method:$NL$lua")
        assertFalse(lua.contains(":downTo("), "#238: no colon dispatch on a number:$NL$lua")
        assertContains(lua, "for i = 0, n - 1 do", message = "#238: the call form is the same loop:$NL$lua")
        assertContains(lua, "for i = n, 1, -1 do", message = "#238: downTo counts down:$NL$lua")
        assertContains(lua, "for i = 1, n do", message = "#238: rangeTo is inclusive:$NL$lua")
        assertEquals("6", evalWith(lua, "sumUntil(4)"), "#238: 0+1+2+3")
        assertEquals("6", evalWith(lua, "sumDown(3)"), "#238: 3+2+1")
        assertEquals("6", evalWith(lua, "sumTo(3)"), "#238: 1+2+3")
        assertEquals("3", evalWith(lua, "#untilValue(3)"), "#238: the value form is a 3-element range")
    }

    @Test
    fun `issue 238 - a stepped numeric for-loop decomposes, in every range spelling`() {
        // Lua had the (start, end, step, direction) decomposition and JS did not, which is exactly why
        // JS emitted `for (const i of ktox_rangeUntil(0, n) step 2)` — a file that will not parse. The
        // decomposition is core's now; this pins that lua's own shape is unchanged by the move, and
        // that `..<` (which fell through to a materialized range) joins it.
        val lua =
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

                fun exclusive(n: Int): Int {
                    var t = 0
                    for (i in 0..<n) t += i
                    return t
                }
                """,
            )
        assertLoads(lua, "#238")
        assertContains(lua, "for i = 0, n - 1, 2 do", message = "#238: the stepped loop is numeric:$NL$lua")
        assertContains(lua, "for i = n, 1, -2 do", message = "#238: a stepped downTo steps down:$NL$lua")
        assertContains(lua, "for i = 0, n - 1 do", message = "#238: `..<` is the exclusive loop:$NL$lua")
        assertEquals("6", evalWith(lua, "evens(6)"), "#238: 0+2+4")
        assertEquals("9", evalWith(lua, "odds(5)"), "#238: 5+3+1")
        assertEquals("6", evalWith(lua, "exclusive(4)"), "#238: 0+1+2+3")
    }

    @Test
    fun `issue 238 - a stepped range VALUE is every step-th value of the range, in both spellings`() {
        // Outside a loop, lua's infix arm used to render `ktox_rangeUntil(0, n), 2` - a multiple-value expression
        // that kept the range and DROPPED the step, silently - and the call form was a nil method; the value form
        // was then refused. It is the runtime's ktox_rangeStep over the range's array now (core's
        // STEPPED_RANGE_VALUE), and the named spelling is the infix one (core rewrites it).
        for (source in listOf(
            "fun r(n: Int) = 0 until n step 2",
            "fun r(n: Int) = (0 until n).step(2)",
            "fun r(n: Int): Int { var t = 0; val p = 0 until n step 2; for (i in p) t += i; return t }",
        )) {
            val lua = transpileSource(source)
            // The named spelling keeps the parentheses it was written with around the range.
            assertContains(lua, "ktox_rangeStep(", false, "#238: `$source` steps the range's values:\n$lua")
            assertContains(lua, "ktox_rangeUntil(0, n)", false, "#238: `$source` steps the range's values:\n$lua")
        }
    }

    /** The extern shape #237 was filed against: pocket2's PocketUnit.kt, trimmed to the ability side. */
    private val externAbilities =
        """
        @NativeName("BaseAbility")
        interface BaseAbility {
            @NativeName("GetAbilityName")
            fun getAbilityName(): String = externalSource()
        }

        @NativeName("PocketMove")
        interface PocketMove : BaseAbility

        interface Marker

        class RealMove : PocketMove, Marker {
            override fun getAbilityName(): String = "tackle"
        }

        class Blank
        """

    @Test
    fun `issue 237 - filterIsInstance over an EXTERN interface is rejected, not silently answered false`() {
        // pocket2's `getAbilities(...).filterIsInstance<PocketMove>()`. PocketMove's definition is
        // SUPPRESSED (@NativeName over an engine handle), so no `PocketMove` table is emitted and
        // nothing at runtime carries the interface's identity: the filter answered NOTHING, every
        // unit reported zero moves, and the battle cast Struggle with every unit on the field — no
        // error, no warning, a clean transpile.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    externAbilities +
                        """

                        fun moves(xs: List<Any>): List<PocketMove> = xs.filterIsInstance<PocketMove>()
                        """,
                )
            }
        val message = failure.message ?: ""
        assertContains(message, "filterIsInstance<PocketMove>()", message = "#237: name the construct: $message")
        assertContains(message, "PocketMove", message = "#237: name the classifier: $message")
        assertContains(message, "Test.kt", message = "#237: name the file: $message")
    }

    @Test
    fun `issue 237 - is and as-safe over an EXTERN interface are rejected the same way`() {
        // The adjacent silent-falses, from the same emission: `ktox_isinstance(it, PocketMove)` and
        // `ktox_as_instance(x, PocketMove)` both read a nil GLOBAL, so the check was false and the
        // cast null for every value. Same root fact as the filter — an interface nobody emits has no
        // runtime identity — so it must fail the same way, at compile time.
        for (construct in listOf(
            "fun check(x: Any): Boolean = x is PocketMove",
            "fun check(x: Any): Boolean = x !is PocketMove",
            "fun cast(x: Any): String = (x as? PocketMove)?.getAbilityName() ?: \"not\"",
            "fun branch(x: Any): String = when (x) { is PocketMove -> \"move\" else -> \"not\" }",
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

    @Test
    fun `issue 237 - a contract's is-implication is not a runtime check and still compiles`() {
        // The sanctioned narrowing pocket2 uses INSTEAD (`isPocketMove`, whose contract smart-casts
        // off the engine's IsValidEntity). A `contract { }` block emits nothing at all, so its `is`
        // is a compile-time implication — rejecting it would have failed the consumer's own
        // workaround for this issue.
        val lua =
            transpileSource(
                """
                import kotlin.contracts.ExperimentalContracts
                import kotlin.contracts.contract

                $externAbilities

                @OptIn(ExperimentalContracts::class)
                fun isPocketMove(ability: Any?): Boolean {
                    contract { returns(true) implies (ability is PocketMove) }
                    return ability != null
                }
                """,
            )
        assertFalse(lua.contains("ktox_isinstance"), "#237: a contract block emits no check:$NL$lua")
        assertFalse(lua.contains("contract("), "#237: `contract` is not a runtime call (#39):$NL$lua")
        assertLoads(lua, "#237")
    }

    @Test
    fun `issue 237 - a SOURCE class or interface answers the subtype question through its table`() {
        // The other half of the same decision: the classifier travelled as a QUOTED STRING and the
        // runtime compared it against the instance's own registered class name, so even the EXACT
        // class answered false (class tables register no name) and a subclass never matched its
        // supertype. The classifier must be the emitted TABLE, which is what `is` already checks.
        val lua =
            transpileSource(
                """
                interface Marker
                open class Base
                class Derived : Base()
                class Tagged : Marker
                class Blank

                fun marked(xs: List<Any>): Int = xs.filterIsInstance<Marker>().size
                fun exact(xs: List<Any>): Int = xs.filterIsInstance<Tagged>().size
                fun sub(xs: List<Any>): Int = xs.filterIsInstance<Base>().size
                fun texts(xs: List<Any>): Int = xs.filterIsInstance<String>().size
                """,
            )
        assertContains(lua, "ktox_filterIsInstance(xs, Marker)", message = "#237: the TABLE, not a name:$NL$lua")
        assertContains(lua, "ktox_filterIsInstance(xs, Tagged)", message = "#237: the TABLE, not a name:$NL$lua")
        assertContains(lua, "ktox_filterIsInstance(xs, Base)", message = "#237: the TABLE, not a name:$NL$lua")
        // A primitive is the one T with no table to reference: its runtime KIND is the whole answer.
        assertContains(lua, "ktox_filterIsInstance(xs, \"string\")", message = "#237: a primitive KIND:$NL$lua")
        assertFalse(
            lua.contains("ktox_filterIsInstance(xs, \"Marker\")"),
            "#237: a classifier NAME is the bug — the runtime cannot answer a subtype question with it:$NL$lua",
        )
        assertLoads(lua, "#237")
        assertEquals("1", evalWith(lua, "marked({Tagged:new(), Blank:new()})"), "#237: an interface matches")
        assertEquals("1", evalWith(lua, "exact({Tagged:new(), Blank:new()})"), "#237: the exact class matches")
        assertEquals("1", evalWith(lua, "sub({Derived:new(), Blank:new()})"), "#237: a subclass matches its super")
        assertEquals("1", evalWith(lua, "texts({1, \"a\"})"), "#237: a primitive still matches")
    }

    @Test
    fun `issue 237 - a classifier with no table in scope FAILS LOUDLY instead of matching nothing`() {
        // The runtime backstop for every classifier the transpiler cannot attribute to a source
        // declaration (a classpath type, a stdlib container, a module that was never required): the
        // name-equality fallback made those answer FALSE for every element. An instance check that
        // cannot be honoured must not answer false.
        val lua = transpileSource("fun f(xs: List<Any>): Int = xs.filterIsInstance<Marker>().size")
        assertContains(lua, "ktox_filterIsInstance(xs, Marker)", message = "#237: the classifier is a table:$NL$lua")
        val thrown =
            evalWith(
                lua,
                "(function() local ok, err = pcall(function() return f({1, \"a\"}) end) " +
                    "return ok and \"NO ERROR\" or (type(err) == \"table\" and err.message or tostring(err)) end)()",
            )
        assertContains(thrown, "cannot be honoured", message = "#237: a nil classifier must throw, not answer 0")
    }

    // ── #235: the rest of the String surface ─────────────────────────────────────────────────

    @Test
    fun `issue 235 - the live AbilityKVUtil shape lowers to a helper that EXISTS and runs`() {
        // pocket2's `AbilityKVUtil.kt:207` writes `name.replaceFirstChar { c -> c.uppercase() }`, and the
        // shipped `build/ktox-dota/.../AbilityKVUtil.lua` carries `ktox_replaceFirstChar(name, …)` —
        // a helper ktox-lib.lua never defined. It was harmless only because nothing in the lua tree
        // calls that function; the standing "pocket2 uses none of #235's surface" guard was already
        // breached. Executed rather than string-matched: the whole defect was output that LOOKS right.
        val lua =
            transpileSource(
                """
                fun titleCase(name: String): String = name.replaceFirstChar { c -> c.uppercase() }
                """,
            )
        assertEquals("Ability_name", evalWith(lua, """titleCase("ability_name")"""), "#235: $lua")
        assertEquals("", evalWith(lua, """titleCase("")"""), "#235: an empty receiver is unchanged: $lua")
    }

    @Test
    fun `issue 235 - a String's characters are its elements, and the answer keeps Kotlin's shape`() {
        // Every collection op ran over a lua STRING: `#s` is its length but `s[i]` is nil, so
        // `ktox_take` answered a table of nothing, `ktox_first` nil, and `filter` indexed a nil
        // predicate argument. The ones that "worked" answered a TABLE where Kotlin answers a String —
        // `table: 0x…` wherever the value was used.
        val lua =
            transpileSource(
                """
                fun digits(s: String): String = s.filter { c -> c.isDigit() }
                fun head(s: String): String = s.take(2)
                fun tail(s: String): String = s.dropLast(2)
                fun firstChar(s: String): String = s.first().toString()
                fun codes(s: String): Int = s.sumOf { c -> c.code }
                fun chunks(s: String): String = s.chunked(2).joinToString("|")
                """,
            )
        assertEquals("12", evalWith(lua, """digits("a1b2")"""), "#235: filter answers a String: $lua")
        assertEquals("ab", evalWith(lua, """head("abcdef")"""), "#235: take answers a String: $lua")
        assertEquals("abcd", evalWith(lua, """tail("abcdef")"""), "#235: dropLast answers a String: $lua")
        assertEquals("a", evalWith(lua, """firstChar("abc")"""), "#235: first answers a Char: $lua")
        assertEquals("195", evalWith(lua, """codes("ab")"""), "#235: a Char's code is readable: $lua")
        assertEquals("ab|cd|ef", evalWith(lua, """chunks("abcdef")"""), "#235: chunked answers Strings: $lua")
    }

    @Test
    fun `issue 235 - an argument the emitter used to drop reaches the helper`() {
        // The eleven silent argument drops. Each of these used to answer the receiver back, -1, false,
        // or NaN, because the emitter rendered Kotlin's arguments POSITIONALLY into helper slots that
        // mean something else — `ignoreCase` into a startIndex, delimiter #2 into a limit.
        val lua =
            transpileSource(
                """
                fun stripped(s: String): String = s.trim('x')
                fun found(s: String): Int = s.indexOf("x", ignoreCase = true)
                fun starts(s: String): Boolean = s.startsWith("AB", ignoreCase = true)
                fun offset(s: String): Boolean = s.startsWith("bc", 1)
                fun parts(s: String): String = s.split("1", "2").joinToString("|")
                fun capped(s: String): String = s.split("_", limit = 2).joinToString("|")
                """,
            )
        assertEquals("a", evalWith(lua, """stripped("xxaxx")"""), "#235: trim's Char argument: $lua")
        assertEquals("1", evalWith(lua, """found("aXbXc")"""), "#235: indexOf's ignoreCase: $lua")
        assertEquals("true", evalWith(lua, """starts("abc")"""), "#235: startsWith's ignoreCase: $lua")
        assertEquals("true", evalWith(lua, """offset("abc")"""), "#235: startsWith's startIndex: $lua")
        assertEquals("a|b|c", evalWith(lua, """parts("a1b2c")"""), "#235: every vararg delimiter: $lua")
        // Kotlin's limit keeps the REMAINDER in the last part; a truncating split answers "a|b".
        assertEquals("a|b_c", evalWith(lua, """capped("a_b_c")"""), "#235: split's limit: $lua")
    }

    @Test
    fun `issue 235 - a String's IntRange overload answers what its two-Int one answers`() {
        // The last of the loud half: `s.substring(1..2)` was refused while nothing lowered the range. Core writes the
        // two-Int overload it is, and every other member that was here is answered by the runtime now (`Regex.find`
        // and `s.hashCode()` below).
        val lua = transpileSource("""fun f(s: String) = s.substring(1..2)""")
        assertEquals("bc", evalWith(lua, """f("abcd")"""), "#235: the range's end is inclusive: $lua")
    }

    @Test
    fun `issue 235 - Regex find answers the match, through the runtime's Regex`() {
        val lua = transpileSource("""fun f(s: String) = Regex("a+").find(s)?.value""")
        assertEquals("aa", evalWith(lua, """f("xaay")"""), "#235: Regex.find is the runtime's Regex object's: $lua")
    }

    @Test
    fun `issue 235 - a String's hashCode answers Kotlin's value`() {
        val lua = transpileSource("""fun f(s: String) = s.hashCode()""")
        assertEquals("110873", evalWith(lua, """f("pen")"""), "#235: Java's String hash: $lua")
    }

    // ── #253: `Type::member` is the member ACCESS, lowered ───────────────────────────────────

    @Test
    fun `issue 253 - an unbound member reference is lowered to the access it names`() {
        // The rendering wrapper this replaces was `function(recv, ...) return recv:member(...) end` —
        // a METHOD call under the SOURCE name, whatever the member is. Silently wrong three ways at
        // once: a stdlib member has no method on a lua string (`recv:isEmpty()` is "attempt to call
        // nil"), a FIELD was called as a method, and a `@get:NativeName` accessor kept the Kotlin
        // name. No emitter could fix that — the member's own rendering is the answer, so the
        // reference lowers to the access and the ordinary machinery renders it.
        val lua =
            transpileSource(
                """
                class Card(val offerId: String) {
                    fun ready(): Boolean = offerId.isEmpty()
                }

                fun blanks(names: List<String>): List<String> = names.filter(String::isEmpty)

                fun lengths(names: List<String>): List<Int> = names.map(String::length)

                fun shout(names: List<String>): List<String> = names.map(String::uppercase)

                fun ids(cards: List<Card>): List<String> = cards.map(Card::offerId)

                fun ready(cards: List<Card>): List<Card> = cards.filter(Card::ready)

                fun unitNames(units: List<BaseNPC>): List<String> = units.map(BaseNPC::unitName)
                """,
            )
        // A stdlib-mapped member FUNCTION takes the runtime helper, exactly as `{ it.isEmpty() }` does.
        assertContains(lua, "return ktox_isEmpty(__ktox_r)", message = "#253: the stdlib mapping:$NL$lua")
        assertContains(lua, "return ktox_uppercase(__ktox_r)", message = "#253: and for every mapping:$NL$lua")
        // A stdlib PROPERTY is the operator its read lowers to.
        assertContains(lua, "return #(__ktox_r)", message = "#253: the stdlib property lowering:$NL$lua")
        // A source FIELD is a field read, not a call.
        assertContains(lua, "return __ktox_r.offerId", message = "#253: a field stays a field:$NL$lua")
        // A source METHOD keeps its method dispatch (the one shape the wrapper got right).
        assertContains(lua, "return __ktox_r:ready()", message = "#253: a source method dispatches:$NL$lua")
        // And a `@get:NativeName` accessor is the engine accessor CALL.
        assertContains(lua, "return __ktox_r:GetUnitName()", message = "#253: the accessor rename:$NL$lua")
        assertFalse(lua.contains("__ktox_r:isEmpty"), "#253: a lua string has no isEmpty method:$NL$lua")
        assertFalse(lua.contains("__ktox_r:length"), "#253: nor a length one:$NL$lua")
        assertFalse(lua.contains("__ktox_r:offerId"), "#253: a field called as a method is nil:$NL$lua")
        assertFalse(lua.contains("__ktox_r:unitName"), "#253: the source accessor name is nil in-engine:$NL$lua")
        assertLoads(lua, "#253")
        // The runtime pin: the emitted wrapper used to die with "attempt to call nil" on the first
        // element. The empty string is the one the filter must KEEP.
        assertEquals(
            "1",
            evalWith(lua, "#blanks({\"\", \"a\"})"),
            "#253: filter(String::isEmpty) keeps exactly the blank",
        )
        assertEquals("3", evalWith(lua, "lengths({\"abc\"})[1]"), "#253: map(String::length) measures")
        assertEquals("AB", evalWith(lua, "shout({\"ab\"})[1]"), "#253: map(String::uppercase) shouts")
    }

    @Test
    fun `issue 253 - the pocket2 takeUnless shape survives the round trip`() {
        // `card.offerId.takeUnless(String::isEmpty)` is the call site the issue was filed from —
        // it failed the JS build outright and emitted a nil method call in lua.
        val lua =
            transpileSource(
                """
                class Card(val offerId: String)

                fun offerOf(card: Card): String? = card.offerId.takeUnless(String::isEmpty)
                """,
            )
        assertContains(lua, "ktox_isEmpty(__ktox_r)", message = "#253: the predicate is the mapping:$NL$lua")
        assertLoads(lua, "#253")
        assertEquals("o1", evalWith(lua, "offerOf(Card:new(\"o1\"))"), "#253: a set id survives")
        assertEquals("nil", evalWith(lua, "offerOf(Card:new(\"\"))"), "#253: a blank id is dropped")
    }

    @Test
    fun `issue 253 - the synthesized arity is the CALL SITE's, not the declaration's`() {
        // Kotlin ADAPTS a reference, so the target's parameter count is not the lambda's. `Card::tag`
        // for `tag(prefix, loud = false)` bound to a `(Card, String) -> String` is called with TWO
        // arguments: a slot per DECLARED parameter would bind `loud` to whatever the call site did not
        // pass instead of leaving it to its default. A vararg adapts the other way — one declared
        // parameter, as many call-site slots as the reference's type says.
        val lua =
            transpileSource(
                """
                class Card(val offerId: String) {
                    fun tag(prefix: String, loud: Boolean = false): String = if (loud) prefix + "!" else prefix

                    fun all(vararg names: String): Int = names.size
                }

                fun tagged(cards: List<Card>): List<String> {
                    val f: (Card, String) -> String = Card::tag
                    return cards.map { c -> f(c, "p") }
                }

                fun shouted(cards: List<Card>): List<String> {
                    val f: (Card, String, Boolean) -> String = Card::tag
                    return cards.map { c -> f(c, "p", true) }
                }

                fun counted(cards: List<Card>): List<Int> {
                    val f: (Card, String, String) -> Int = Card::all
                    return cards.map { c -> f(c, "x", "y") }
                }
                """,
            )
        assertContains(lua, "function(__ktox_r, __ktox_a0)", message = "#253: the adapted arity:$NL$lua")
        assertContains(lua, "function(__ktox_r, __ktox_a0, __ktox_a1)", message = "#253: and the full one:$NL$lua")
        assertLoads(lua, "#253")
        assertEquals("p", evalWith(lua, "tagged({Card:new(\"o1\")})[1]"), "#253: the default still applies")
        assertEquals("p!", evalWith(lua, "shouted({Card:new(\"o1\")})[1]"), "#253: and a passed argument arrives")
        assertEquals("2", evalWith(lua, "counted({Card:new(\"o1\")})[1]"), "#253: a vararg takes every slot")
    }

    @Test
    fun `issue 253 - the BOUND and OBJECT reference forms are untouched`() {
        // Only the TYPE-qualified form lowers. A bound `recv::member` still expands to the wrapper
        // that closes over its receiver, and an object member is still the detached static — both
        // already carried the member's resolved name, which is why they were never wrong.
        val lua =
            transpileSource(
                """
                object Cleaner {
                    fun wipe(u: BaseNPC) {
                        u.removeSelf()
                    }
                }

                fun strip(u: BaseNPC, names: List<String>) {
                    names.forEach { n -> u.removeSelf() }
                }

                fun wipeAll(units: List<BaseNPC>) {
                    units.forEach(Cleaner::wipe)
                }

                fun alive(u: BaseNPC, flags: List<String>): List<String> = flags.filter { f -> u.isAlive }
                """,
            )
        assertContains(lua, "Cleaner.wipe", message = "#253: object refs stay detached statics:$NL$lua")
        assertFalse(lua.contains("__ktox_r"), "#253: nothing else grows a synthesized receiver:$NL$lua")
        assertLoads(lua, "#253")
    }

    // ── #244/#251: Kotlin's `field` keyword ──────────────────────────────────────────────────

    @Test
    fun `issue 251 - a METHOD named field called from an accessor stays a method call`() {
        // The `field`-keyword lowering was a `Regex("\\bfield\\b")` over the ALREADY-EMITTED accessor
        // body, so it rewrote a method NAME: `self:field(3)` became `self:self.strength(3)`, which is
        // not even parseable — the whole vscript failed to LOAD with "function arguments expected".
        val lua =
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
        assertContains(lua, "return ktox_wrap32(self:field(3) + self.strength)", message = "#251: the call keeps its name:$NL$lua")
        assertFalse(lua.contains("self:self."), "#251: the callee must not be rewritten:$NL$lua")
        assertLoads(lua, "#251")
    }

    @Test
    fun `issue 244 - a field string LITERAL inside an accessor survives`() {
        // The textual pass rewrote the CONTENTS of a string: `local prefix = "field"` became
        // `local prefix = "self.label"`. It loaded fine and produced the wrong string — the worst
        // shape there is.
        val lua =
            transpileSource(
                """
                class Box {
                    var label: String = ""
                        get() {
                            val prefix = "field"
                            return prefix + field
                        }
                }
                """,
            )
        assertContains(lua, """local prefix = "field"""", message = "#244: a string literal is not code:$NL$lua")
        assertContains(lua, "return prefix .. self.label", message = "#244: the real read still lowers:$NL$lua")
        assertLoads(lua, "#244")
    }

    @Test
    fun `issue 244 - a lambda PARAMETER named field inside an accessor stays a parameter`() {
        // `function(self.count)` is not a parameter list: the emitted file failed to load on
        // "')' expected". A parameter is a DECLARATION, never a backing-field read, and its uses
        // inside the lambda are shadowed by it.
        val lua =
            transpileSource(
                """
                class Box {
                    var count: Int = 0
                        get() {
                            val doubled = listOf(1, 2, 3).map { field -> field * 2 }
                            return field + doubled.size
                        }
                }
                """,
            )
        assertContains(lua, "function(field)", message = "#244: the parameter keeps its name:$NL$lua")
        assertContains(lua, "return ktox_imul(field, 2)", message = "#244: and its uses read the parameter:$NL$lua")
        assertContains(lua, "return ktox_wrap32(self.count + #(doubled))", message = "#244: the real read still lowers:$NL$lua")
        assertLoads(lua, "#244")
    }

    @Test
    fun `issue 244 - field inside an accessor does not lower into an accessor SELF-CALL`() {
        // The regression pin for the lowering's own hazard: `field` cannot simply become
        // `this.<prop>` and be left to the ordinary member machinery, because the accessor rewrite
        // would then make the accessor call ITSELF — `function Box:getQuantity() return
        // self:getQuantity() end`, unbounded recursion in place of a field read.
        val lua =
            transpileSource(
                """
                class Box {
                    var quantity: Int = 1
                        get() {
                            return field + 1
                        }
                        set(value) {
                            field = value * 2
                            field += 1
                            field++
                        }
                }
                """,
            )
        assertContains(lua, "return ktox_wrap32(self.quantity + 1)", message = "#244: the getter reads the field:$NL$lua")
        assertContains(lua, "self.quantity = ktox_imul(value, 2)", message = "#244: the setter writes the field:$NL$lua")
        // The compound and the increment write STORAGE too — every write shape, not just plain `=`.
        assertContains(lua, "self.quantity = ktox_wrap32(self.quantity + 1)", message = "#244: compound writes storage:$NL$lua")
        assertFalse(lua.contains("self:getQuantity()"), "#244: the getter must not call itself:$NL$lua")
        assertFalse(lua.contains("self:setQuantity("), "#244: the setter must not call itself:$NL$lua")
        assertLoads(lua, "#244")
    }

    @Test
    fun `issue 244 - field in an accessor of a property with NO backing field is REJECTED`() {
        // An EXTENSION property has no storage at all, so `field` inside its accessor named a
        // backing field that does not exist. The textual pass emitted `self.name` — a read of a
        // field nobody ever writes, nil forever.
        val error =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    class Slot(val id: Int)

                    val Slot.label: String
                        get() {
                            return field
                        }
                    """,
                )
            }
        assertContains(error.message ?: "", "label", message = "#244: the rejection names the property")
        assertContains(error.message ?: "", "Test.kt", message = "#244: the rejection names the file")
    }


    @Test
    fun `issue 252 - a NULLABLE == is null-tolerant here by construction`() {
        // The JS half of #252 needed a lowering: `==` between two nullable operands emitted `===`, so
        // an explicit null and a field the wire dropped compared UNEQUAL. lua needs none — a missing
        // key IS nil, so the raw operator already answers Kotlin's question. Pinned rather than
        // assumed, so the core stamp the JS side now reads can never quietly change this rendering.
        val lua =
            transpileSource(
                """
                class Offer(val id: String, val tag: String?) {
                    override fun equals(other: Any?): Boolean {
                        val o = (other as Offer?) ?: return false
                        return id == o.id && tag == o.tag
                    }
                    override fun hashCode(): Int = id.length
                }

                fun sameTag(a: String?, b: String?): Boolean = a == b
                fun differentTag(a: String?, b: String?): Boolean = a != b
                fun sameOffer(a: Offer, b: Offer): Boolean = a == b
                fun nullCheck(a: String?): Boolean = a == null
                """,
            )
        val sameTagBody = lua.substringAfter("function sameTag(a, b)").substringBefore("end")
        assertContains(sameTagBody, "return a == b", false, "#252: the raw operator is the answer:$NL$lua")
        val differentTagBody = lua.substringAfter("function differentTag(a, b)").substringBefore("end")
        assertContains(differentTagBody, "return a ~= b", false, "#252: and `!=` is `~=`:$NL$lua")
        assertLoads(lua, "#252")

        assertEquals("true", evalWith(lua, "sameTag(nil, nil)"), "#252: two nils are equal")
        assertEquals("false", evalWith(lua, "differentTag(nil, nil)"), "#252: `!=` on two nils is false")
        assertEquals("false", evalWith(lua, """sameTag("", nil)"""), "#252: a present empty string is not nil")
        assertEquals("true", evalWith(lua, "nullCheck(nil)"), "#252: the null check still answers")
        // The field shape, through the comparer and the declared equality it calls: a constructed
        // offer whose tag is nil against the wire form of itself, which has no `tag` key at all.
        assertEquals(
            "true",
            evalWith(lua, """sameOffer(Offer:new("x", nil), {id = "x"})"""),
            "#252: an explicit nil field equals an absent key",
        )
        assertEquals(
            "false",
            evalWith(lua, """sameOffer(Offer:new("x", "a"), {id = "x"})"""),
            "#252: and a PRESENT tag still differs from an absent one",
        )
    }
}
