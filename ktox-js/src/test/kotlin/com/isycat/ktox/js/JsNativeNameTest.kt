package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class JsNativeNameTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-nativename-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `bare member calls inside apply target the scope receiver, not the enclosing this`() {
        // pocket2 KTOX-ISSUES #139 (the CALL half of #104): `label(...).apply { addClass("x") }`
        // emitted a BARE GLOBAL call in free functions (a TypeError that killed every
        // unit-frame update) and hijacked the ENCLOSING class's `this` inside class members
        // (tooltip type-icon classes stamped onto the player-frame ROOT panel).
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            interface Deco {
                @NativeName("AddClass")
                fun addClass(name: String)
            }

            fun decorate(d: Deco) {
                d.apply {
                    addClass("Badge")
                }
            }

            class Frame {
                fun tag(d: Deco) {
                    d.apply {
                        addClass("TypeIcon")
                    }
                }
            }
            """.trimIndent(),
        )
        assertContains(js, """self.AddClass("Badge")""")
        assertContains(js, """self.AddClass("TypeIcon")""")
        assertFalse(js.contains("this.AddClass"), "apply-member call must not hijack the enclosing this:\n$js")
        assertFalse(
            Regex("""(?<![.\w])AddClass\(""").containsMatchIn(js),
            "apply-member call must not emit a bare global call:\n$js",
        )
    }

    @Test
    fun `NativeName on function renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("GameUI_ActivateGameUI")
            fun activateGameUI() {}

            fun use() {
                activateGameUI()
            }
            """.trimIndent(),
        )
        // The call site should use the native name.
        assertContains(
            js,
            """
            function use() {
                GameUI_ActivateGameUI();
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName on external function renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("GameUI_ActivateGameUI")
            external fun activateGameUI()

            fun use() {
                activateGameUI()
            }
            """.trimIndent(),
        )
        // The call site should use the native name.
        assertContains(
            js,
            """
            function use() {
                GameUI_ActivateGameUI();
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName suppresses implementation-less binding declarations only`() {
        // A binding to an existing native symbol has NO implementation of its own:
        // `external fun` or an `externalSource()` body. Those stay suppressed.
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource

            @NativeName("nativeGetHealth")
            external fun getHealth(): Int

            @NativeName("nativeGetMana")
            fun getMana(): Int = externalSource()
            """.trimIndent(),
        )
        assertFalse(js.contains("function nativeGetHealth"), "external fun binding must be suppressed")
        assertFalse(js.contains("function getHealth"), "external fun binding must be suppressed")
        assertFalse(js.contains("function nativeGetMana"), "externalSource() binding must be suppressed")
        assertFalse(js.contains("function getMana"), "externalSource() binding must be suppressed")
    }

    @Test
    fun `NativeName on a function with a REAL body emits the definition under the native name`() {
        // pocket2 KTOX-ISSUES #38: a bodied non-extension @NativeName function is a DEFINITION
        // to rename, not an extern binding — suppressing it emitted empty files whose call
        // sites referenced a nil global.
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("nativeGetHealth")
            fun getHealth(): Int {
                return 100
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function nativeGetHealth() {
                return 100;
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("function getHealth"), "the Kotlin name must not appear in the definition")
    }

    @Test
    fun `NativeName NORMAL emits function declaration with native name`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior

            @NativeName("nativeGetHealth", TranspileBehavior.NORMAL)
            fun getHealth(): Int {
                return 100
            }
            """.trimIndent(),
        )
        // NORMAL: definition IS emitted using the native name.
        assertContains(
            js,
            """
            function nativeGetHealth() {
                return 100;
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("function getHealth"), "NORMAL: Kotlin name must not appear in declaration")
    }

    @Test
    fun `a same-named extension does not strip a member's native name`() {
        // pocket2: an engine panel declares `@NativeName("Children") fun children()`, and a helper
        // extension of the same name was written beside it. The frontend resolved the call to the
        // MEMBER — correctly — but the extension's presence in the routing map cost the member its
        // native name, so the call emitted `panel.children()`: neither the extension's free face nor
        // the engine's `Children()`, and a TypeError on a method no panel has.
        // The member is CLASSPATH-resolved (game.CompiledNode), as an engine type always is: the
        // same collision written entirely in transpiled source resolves correctly, so source-only
        // coverage called this fixed.
        val js = transpileSource(
            """
            import game.CompiledNode

            fun CompiledNode.children(): List<CompiledNode> = emptyList()

            fun walk(n: CompiledNode): Int = n.children().size
            """.trimIndent(),
        )
        assertContains(js, "n.Children()")
        assertFalse(js.contains("n.children()"), "the member keeps its native name:\n$js")
    }

    @Test
    fun `NativeName NONE suppresses class declaration`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("CDOTABaseNPC")
            class Hero(val health: Int)
            """.trimIndent(),
        )
        // NONE (default): class definition must NOT be emitted.
        assertFalse(js.contains("class CDOTABaseNPC"), "NONE: native class definition must be suppressed")
        assertFalse(js.contains("class Hero"), "NONE: Kotlin class definition must be suppressed")
    }

    @Test
    fun `NativeName NORMAL emits class declaration with native name`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior

            @NativeName("CDOTABaseNPC", TranspileBehavior.NORMAL)
            class Hero(val health: Int)
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class CDOTABaseNPC {
                constructor(health) {
                    this.health = health;
                }
                toString() { return "Hero"; }
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("class Hero"), "NORMAL: original class name must not appear")
    }

    @Test
    fun `NativeName NONE suppresses definition and NORMAL emits definition with native name`() {
        // End-to-end example: an externalSource() BINDING suppresses its definition, NORMAL
        // emits it; both rename call sites.
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior
            import com.isycat.ktox.annotations.externalSource

            @NativeName("${'$'}") // or @NativeName("${'$'}", TranspileBehavior.NONE)
            fun dollar(): String = externalSource()

            @NativeName("d2", TranspileBehavior.NORMAL)
            fun dollarTwo(): String = "!"

            fun test() {
                val d = dollar()
                val f = d + dollarTwo()
            }
            """.trimIndent(),
        )
        // NONE: dollar() definition must NOT be emitted
        assertFalse(js.contains("function dollar"), "NONE: dollar definition must be suppressed")
        assertFalse(js.contains("""function ${'$'}"""), "NONE: native dollar definition must be suppressed")
        // NORMAL: dollarTwo() definition IS emitted as d2()
        assertContains(
            js,
            """
            function d2() {
                return "!";
            }
            """.trimIndent(),
        )
        // Call sites use native names regardless of behavior
        assertContains(
            js,
            """
            function test() {
                const d = ${'$'}();
                const f = d + d2();
            }
            """.trimIndent(),
        )
    }


    @Test
    fun `NativeName NORMAL on classpath dependency uses native name for member access`() {
        // js.Baker is a compiled class with @NativeName("JsBaker", TranspileBehavior.NORMAL)
        // and property accessors @get:NativeName("getBread") / @set:NativeName("setBread").
        // Verifies that the reflection-based native-name reader correctly reads
        // both class-level and member-level @NativeName from compiled annotations that
        // carry a non-default `transpileBehavior` — confirming "across JARs" works for NORMAL.
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Baker
                fun useBaker(b: Baker) {
                    val x = b.bread
                    b.bread = "rye"
                }
                """.trimIndent()
            )
        }

        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            js,
            """
            function useBaker(b) {
                const x = b.getBread();
                b.setBread("rye");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `ReplaceReferencesWithLiteral suppresses declaration and replaces references`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral

            @ReplaceReferencesWithLiteral("GameEvents.Subscribe")
            val gameEventsSubscribe: Any = TODO()

            fun use() {
                val fn = gameEventsSubscribe
            }
            """.trimIndent(),
        )
        // Reference should be inlined as the literal value — a quoted JS string, matching the
        // annotation's documented "string literal" semantics (and the Lua target / real event-name
        // bindings such as "entity_killed"), not a bare identifier.
        assertContains(
            js,
            """
            function use() {
                const fn = "GameEvents.Subscribe";
            }
            """.trimIndent(),
        )
        // The `const gameEventsSubscribe = ...` declaration should NOT appear.
        assertFalse(js.contains("const gameEventsSubscribe"), "Declaration must be suppressed")
    }

    @Test
    fun `NativeName get on classpath property uses getter function`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(b: Base) {
                    val h = b.health
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(b) {
                const h = b.GetHealth();
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("b.health"), "Should not access field directly")
    }

    @Test
    fun `NativeName set on classpath property uses setter function`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(b: Base) {
                    b.health = 200
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(b) {
                b.SetHealth(200);
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("b.health"), "Should not assign field directly")
    }

    @Test
    fun `NativeName compound plusAssign on classpath property uses getter and setter`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(b: Base) {
                    b.health += 25
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(b) {
                b.SetHealth(((b.GetHealth() + 25) | 0));
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("b.health"), "Should not access field directly in compound assign")
    }

    @Test
    fun `NativeName on classpath interface property uses getter function`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                fun test(h: CScriptHeroList) {
                    val p = h.potato
                    val p2 = h.potato2
                    h.potato2 = "new"
                    val p3 = h.potato3
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(h) {
                const p = h.GetPotato();
                const p2 = h.GetPotato2();
                h.SetPotato2("new");
                const p3 = h.potato3;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName on explicit lambda parameter property uses native name`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(items: List<Base>) {
                    items.forEach { b: Base ->
                        val h = b.health
                    }
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(js, "b.GetHealth()")
        assertFalse(js.contains("b.health"), "Should use GetHealth() inside lambda")
    }

    @Test
    fun `get and set NativeName on source constructor param uses getter and setter calls`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            open class Panel(
                @get:NativeName("BAcceptsFocus")
                @set:NativeName("SetAcceptsFocus")
                open var acceptsfocus: Boolean? = null,
            )

            class GoodDayHud : Panel() {
                fun onLoad() {
                    acceptsfocus = true
                    val focusval = acceptsfocus
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class GoodDayHud extends Panel {
                onLoad() {
                    this.SetAcceptsFocus(true);
                    const focusval = this.BAcceptsFocus();
                }
                toString() { return "GoodDayHud"; }
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `get and set NativeName on source body property uses getter and setter calls`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            class Entity {
                @get:NativeName("GetHealth")
                @set:NativeName("SetHealth")
                var health: Int = 100

                fun useHealth() {
                    health = 200
                    val h = health
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class Entity {
                constructor() {
                    this.health = 100;
                }
                GetHealth() {
                    return this.health;
                }
                SetHealth(value) {
                    this.health = value;
                }
                useHealth() {
                    this.SetHealth(200);
                    const h = this.GetHealth();
                }
                toString() { return "Entity"; }
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `get NativeName only on source constructor param uses getter call for reads`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            open class Widget(
                @get:NativeName("IsVisible")
                open var visible: Boolean = true,
            )

            class MyWidget : Widget() {
                fun check() {
                    val v = visible
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class MyWidget extends Widget {
                check() {
                    const v = this.IsVisible();
                }
                toString() { return "MyWidget"; }
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `local variable with same name as NativeName property is not intercepted`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            open class Widget(
                @get:NativeName("IsVisible")
                @set:NativeName("SetVisible")
                open var visible: Boolean = true,
            )

            fun process(visible: Boolean) {
                val x = visible
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function process(visible) {
                const x = visible;
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `NativeName set and get on also lambda receiver resolves to getter and setter calls`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            class TestCatOwooOo(
                @get:NativeName("GetCatName")
                @set:NativeName("SetCatName")
                var name: String,
            ) {
                companion object {
                    fun isCute(cat: TestCatOwooOo): Boolean = true
                }
            }

            fun main() {
                val tc = TestCatOwooOo("teacup").also {
                    it.name = "teacup"
                    println(it.name)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function main() {
                const tc = (() => { const __ktox_receiver = new TestCatOwooOo("teacup"); ((it) => {
                    it.SetCatName("teacup");
                    console.log(it.GetCatName());
                })(__ktox_receiver); return __ktox_receiver; })();
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `NativeName constructor init emits setter call not field assign`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            class TestCatOwooOo(
                @get:NativeName("GetCatName")
                @set:NativeName("SetCatName")
                var name: String,
            ) {
                companion object {
                    fun isCute(cat: TestCatOwooOo): Boolean = true
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class TestCatOwooOo {
                constructor(name) {
                    this.SetCatName(name);
                }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `NativeName in also inside sequenceOf all resolves correctly`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            class TestCatOwooOo(
                @get:NativeName("GetCatName")
                @set:NativeName("SetCatName")
                var name: String,
            ) {
                companion object {
                    fun isCute(cat: TestCatOwooOo): Boolean = true
                }
            }

            fun main() {
                val allCute = sequenceOf(
                    TestCatOwooOo("teacup").also {
                        it.name = "teacup"
                        println(it.name)
                    }
                ).all(TestCatOwooOo.Companion::isCute)
                val allCute2 = sequenceOf(
                    TestCatOwooOo("teacup")
                ).all(TestCatOwooOo.Companion::isCute)
            }
            """.trimIndent(),
        )
        assertContains(js, "it.SetCatName(\"teacup\")")
        assertContains(js, "it.GetCatName()")
        assertContains(js, "Sequence_N_ext_all(")
        // `.every(` alone passed for years while the CALLBACK named `TestCatOwooOo.Companion.isCute` —
        // an object that does not exist at runtime, since companion members emit as statics on the
        // class. A well-formed call around a broken callback looks exactly like a working one, so the
        // callback is what has to be asserted.
        assertContains(js, "TestCatOwooOo.isCute")
        assertTrue(!js.contains("TestCatOwooOo.Companion"), "the companion is not a runtime object:\n$js")
    }

    @Test
    fun `a compiled plain var is not hijacked by a same-stemmed getX(arg) method`() {
        // js.Positioned is a COMPILED fixture with a plain `var position` AND a one-arg
        // `@NativeName("GetPosition") fun getPosition(Boolean)`. The read and the write of the
        // property must stay plain field access — the arg-taking method is not an accessor.
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Positioned
                fun f(p: Positioned, x: String) {
                    p.position = x
                    val y = p.position
                }
                """.trimIndent(),
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(js, "p.position = x")
        assertContains(js, "const y = p.position")
        assertFalse(js.contains("GetPosition"), "a var read/write must not borrow getPosition(arg):\n$js")
    }

    @Test
    fun `a plain var write is not hijacked by a same-stemmed getX method on another type`() {
        // pocket2: `card.style.position = "..."` emitted `card.style.GetPosition = "..."` — a WRITE
        // to a plain `var position` was renamed with the @NativeName of an unrelated `getPosition`
        // METHOD (which even takes an argument, so it is not a getter) on a DIFFERENT type.
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            class Sty {
                var position: String? = null
            }
            class Pnl {
                val style: Sty = Sty()
                @NativeName("GetPosition")
                fun getPosition(arg: Boolean): Int = 0
            }
            fun f(p: Pnl, x: String) {
                p.style.position = x
            }
            """.trimIndent(),
        )
        assertContains(js, "p.style.position = x")
        assertFalse(js.contains("GetPosition = "), "a var write must not use a getX method name:\n$js")
    }
}
