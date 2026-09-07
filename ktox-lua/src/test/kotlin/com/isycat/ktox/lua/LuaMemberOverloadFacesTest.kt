package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every FACE of a call to an overloaded MEMBER reaches the overload the frontend bound it to, and
 * the declaration emits under the same name that face spells — for a callee declared in source and
 * for one that exists on the classpath only. Executed under LuaJ, because each of these misrouted
 * SILENTLY: valid lua that ran the wrong overload, or a nil method.
 *
 * The faces: a subclass overload beside an inherited member, a companion overload beside an
 * instance member (bare and dotted), an override with roots that emit under different names, a
 * bound callable reference, an interface default copied into an implementor, an override of a
 * `@NativeName` root, the bare face inside the class, the lua interface stub, the classpath
 * library consumer, and questkit's four-overload set with a function-typed member.
 */
class LuaMemberOverloadFacesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-member-overload-faces").toFile()

    private fun transpile(
        source: String,
        fileName: String,
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(
        chunks: List<String>,
        entry: String = "probe",
    ): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        chunks.forEachIndexed { i, chunk -> globals.load(chunk, "@Chunk$i.lua").call() }
        return globals.get(entry).call().tojstring()
    }

    private fun probe(
        source: String,
        entry: String = "probe",
    ): Pair<String, String> {
        val lua = transpile(source, "Test.kt")
        val got = runCatching { run(listOf(lua), entry) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$lua", it) }
        return lua to got
    }

    @Test
    fun `a subclass overload beside an inherited member does not shadow it`() {
        val (lua, got) =
            probe(
                """
                open class B {
                    fun f(x: Int): String = "B-int:" + x
                }

                class S : B() {
                    fun f(x: String): String = "S-str:" + x
                }

                fun probe(): String {
                    val s = S()
                    val asBase: B = S()
                    return s.f(1) + " | " + s.f("a") + " | " + asBase.f(2)
                }
                """,
            )
        assertEquals("B-int:1 | S-str:a | B-int:2", got, lua)
    }

    @Test
    fun `a companion overload beside an instance member routes bare and dotted`() {
        val (lua, got) =
            probe(
                """
                class C {
                    fun f(x: Int): String = "inst:" + x

                    fun go(): String = f("a") + " " + f(1)

                    companion object {
                        fun f(x: String): String = "comp:" + x

                        fun pair(): String = f("p") + " " + C().f(3)
                    }
                }

                fun probe(): String = C().go() + " " + C.f("z") + " " + C.pair()
                """,
            )
        assertEquals("comp:a inst:1 comp:z comp:p inst:3", got, lua)
    }

    @Test
    fun `an override with roots of different emitted names answers to every root`() {
        val (lua, got) =
            probe(
                """
                interface A {
                    fun f(x: Int): String

                    fun f(s: String): String
                }

                interface B {
                    fun f(x: Int): String
                }

                class C : A, B {
                    override fun f(x: Int): String = "int:" + x

                    override fun f(s: String): String = "str:" + s
                }

                fun probe(): String {
                    val a: A = C()
                    val b: B = C()
                    val c = C()
                    return a.f(1) + " " + a.f("x") + " " + b.f(2) + " " + c.f(3) + " " + c.f("y")
                }
                """,
            )
        assertEquals("int:1 str:x int:2 int:3 str:y", got, lua)
    }

    @Test
    fun `a bound callable reference to an overloaded member forwards to that overload`() {
        val (lua, got) =
            probe(
                """
                class V {
                    fun f(x: Int): String = "int:" + x

                    fun f(s: String): String = "str:" + s

                    fun own(): (Int) -> String = ::f

                    fun ownText(): (String) -> String = ::f
                }

                fun probe(): String {
                    val v = V()
                    val g: (Int) -> String = v::f
                    val h: (String) -> String = v::f
                    return g(1) + " " + h("a") + " " + v.own()(2) + " " + v.ownText()("b")
                }
                """,
            )
        assertEquals("int:1 str:a int:2 str:b", got, lua)
    }

    @Test
    fun `interface default overloads materialize in an implementor under their own names`() {
        val (lua, got) =
            probe(
                """
                interface I {
                    fun f(x: Int): String = "i-int:" + x

                    fun f(s: String): String = "i-str:" + s
                }

                class C : I

                class D : I {
                    override fun f(x: Int): String = "d-int:" + x
                }

                fun probe(): String {
                    val c = C()
                    val d = D()
                    val asI: I = D()
                    return c.f(1) + " " + c.f("a") + " " + d.f(2) + " " + d.f("b") + " " + asI.f(3) + " " + asI.f("c")
                }
                """,
            )
        assertEquals("i-int:1 i-str:a d-int:2 i-str:b d-int:3 i-str:c", got, lua)
        // The default D overrides is provided under the override's name; nothing spells `f`.
        assertTrue(!lua.contains("function D:f("), "an overridden default is not materialized again:\n$lua")
    }

    @Test
    fun `an override takes its NativeName root's name beside an unannotated overload`() {
        val (lua, got) =
            probe(
                """
                import com.isycat.ktox.annotations.NativeName

                open class B {
                    @NativeName("Engine_f")
                    open fun f(x: Int): String = "B" + x

                    fun f(s: String): String = "Bs" + s
                }

                class S : B() {
                    override fun f(x: Int): String = "S" + x
                }

                fun probe(): String {
                    val s = S()
                    val asBase: B = S()
                    return s.f(1) + " " + asBase.f(2) + " " + s.f("a") + " " + asBase.f(7) + asBase.f("q")
                }
                """,
            )
        assertEquals("S1 S2 Bsa S7Bsq", got, lua)
        assertContains(lua, "function S:Engine_f(", message = "the override emits under its root's native name:\n$lua")
    }

    @Test
    fun `the bare face inside the class and the companion face run`() {
        val (lua, got) =
            probe(
                """
                class Timers {
                    fun createTimer(delay: Float): Int = 1

                    fun createTimer(delay: Float, repeats: Int): Int = 2

                    fun both(): Int = createTimer(1f) * 10 + createTimer(1f, 2)

                    fun viaCompanion(): String = make(2) + " " + make("y")

                    companion object {
                        fun make(kind: Int): String = "int:" + kind

                        fun make(kind: String): String = "str:" + kind

                        fun pair(): String = make(1) + " " + make("x")
                    }
                }

                fun probe(): String =
                    "" + Timers().both() + " " + Timers.pair() + " " + Timers().viaCompanion() + " " +
                        Timers.make(3) + " " + Timers.make("z")
                """,
            )
        assertEquals("12 int:1 str:x int:2 str:y int:3 str:z", got, lua)
    }

    @Test
    fun `an interface stub carries the overload suffix its implementors emit under`() {
        val (lua, got) =
            probe(
                """
                interface Shape {
                    fun area(scale: Int): Int

                    fun area(label: String): String
                }

                class Square(val side: Int) : Shape {
                    override fun area(scale: Int): Int = side * side * scale

                    override fun area(label: String): String = label + ":" + (side * side)
                }

                fun probe(): String {
                    val shape: Shape = Square(3)
                    return "" + shape.area(2) + " " + shape.area("sq")
                }
                """,
            )
        assertEquals("18 sq:9", got, lua)
        assertContains(lua, "function Shape:area_Int(scale) end", message = "the stub names the Int overload:\n$lua")
        assertContains(lua, "function Shape:area_String(label) end", message = "the stub names the String overload:\n$lua")
        assertTrue(!lua.contains("function Shape:area("), "no unsuffixed stub may remain:\n$lua")
    }

    @Test
    fun `questkit's four chooses overloads route by the frontend`() {
        val (lua, got) =
            probe(
                """
                class Choice(val text: String)

                class Row(val text: String)

                class Step(val count: Int)

                class PlayerVoice {
                    val log = mutableListOf<String>()

                    fun chooses(vararg choices: Choice): Step {
                        log.add("many:" + choices.size)
                        return Step(choices.size)
                    }

                    infix fun chooses(text: String): Row {
                        log.add("text:" + text)
                        return Row(text)
                    }

                    infix fun chooses(text: () -> String): Row {
                        val t = text()
                        log.add("fn:" + t)
                        return Row(t)
                    }

                    infix fun chooses(choice: Choice): Row {
                        log.add("row:" + choice.text)
                        return Row(choice.text)
                    }
                }

                fun probe(): String {
                    val player = PlayerVoice()
                    val a = Choice("a")
                    val s1 = player.chooses(a, Choice("b")).count
                    val r1 = (player chooses "Okay").text
                    val r2 = (player chooses { "Late" }).text
                    val r3 = (player chooses a).text
                    val r4 = player.chooses(a).text
                    val r5 = player.chooses { "Block" }.text
                    return "" + s1 + "," + r1 + "," + r2 + "," + r3 + "," + r4 + "," + r5 + " | " + player.log.joinToString(";")
                }
                """,
            )
        assertEquals("2,Okay,Late,a,a,Block | many:2;text:Okay;fn:Late;row:a;row:a;fn:Block", got, lua)
    }

    @Test
    fun `an object literal overriding an overloaded member answers through the interface`() {
        val (lua, got) =
            probe(
                """
                interface I {
                    fun f(x: Int): String

                    fun f(s: String): String

                    fun both(): String = f(1) + "+" + f("d")
                }

                fun make(tag: String): I =
                    object : I {
                        override fun f(x: Int): String = tag + "-int:" + x

                        override fun f(s: String): String = tag + "-str:" + s
                    }

                fun probe(): String {
                    val o = make("o")
                    return o.f(2) + " " + o.f("a") + " " + o.both()
                }
                """,
            )
        assertEquals("o-int:2 o-str:a o-int:1+o-str:d", got, lua)
    }

    /**
     * The library is compiled on the test classpath ([overloadlib.Voice], [overloadlib.Pair2]);
     * the consumer is transpiled with the library as a classpath dependency only, and runs against
     * the lua the library's own source emits.
     */
    @Test
    fun `a consumer of a classpath library calls the names the library emits`() {
        val librarySource = File("src/test/kotlin/overloadlib/OverloadLibrary.kt")
        assertTrue(librarySource.isFile, "the fixture library source must be readable from the module dir: ${librarySource.absolutePath}")
        val libraryLua = transpile(librarySource.readText(), "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import overloadlib.Choice
                import overloadlib.Pair2
                import overloadlib.Voice

                fun probe(): String {
                    val v = Voice()
                    val a = Choice("a")
                    val b = Choice("b")
                    val r1 = v.chooses(a, b)
                    val r2 = v chooses "hi"
                    val r3 = v chooses a
                    val r4 = v.chooses(a)
                    val r5 = v.chooses()
                    val p = Pair2()
                    return r1 + "," + r2 + "," + r3 + "," + r4 + "," + r5 + " | " + v.log.joinToString(";") +
                        " | " + p.f(1) + " " + p.f("s")
                }
                """,
                "Consumer.kt",
            )
        val got = run(listOf(libraryLua, consumerLua))
        assertEquals(
            "vararg,text,row,row,vararg | vararg:2;text:hi;row:a;row:a;vararg:0 | int:1 str:s",
            got,
            "library:\n$libraryLua\nconsumer:\n$consumerLua",
        )
    }

    @Test
    fun `a bare reference to a top-level function beside a same-named member takes the top-level`() {
        val (lua, got) =
            probe(
                """
                fun f(x: Int): String = "top:" + x

                class V {
                    fun f(s: String): String = "mem:" + s

                    fun own(): (Int) -> String = ::f

                    fun ownMember(): (String) -> String = ::f
                }

                fun probe(): String = V().own()(1) + " " + V().ownMember()("a")
                """,
            )
        assertEquals("top:1 mem:a", got, lua)
    }

    @Test
    fun `a bare overload call inside an instance-like object dispatches on the object`() {
        val (lua, got) =
            probe(
                """
                open class Base

                object Inst : Base() {
                    fun go(x: Int): String = "gi" + x

                    fun go(s: String): String = "gs" + s

                    fun both(): String = go(1) + go("a")
                }

                fun probe(): String = Inst.both() + " " + Inst.go(2)
                """,
            )
        assertEquals("gi1gsa gi2", got, lua)
    }

    /**
     * The refusal is keyed on the object's IDENTITY: `Outer.Util` and `Util` share a simple name, and
     * comparing names let the member import into the namesake through as a bare global.
     */
    @Test
    fun `a member import of an instance-like object's overload into its namesake is refused`() {
        val thrown =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import Outer.Util.go

                    open class Base

                    object Outer {
                        object Util : Base() {
                            fun go(x: Int): String = "gi" + x

                            fun go(s: String): String = "gs" + s
                        }
                    }

                    object Util {
                        fun run(): String = go(1) + go("a")
                    }

                    fun probe(): String = Util.run()
                    """,
                    "Test.kt",
                )
            }
        assertContains(thrown.message.orEmpty(), "INSTANCE-LIKE object 'Util'")
    }

    @Test
    fun `an interface default overloading an Any member's name materializes in the implementor`() {
        val (lua, got) =
            probe(
                """
                interface I {
                    fun toString(prefix: String): String = prefix + "!"

                    fun equals(other: Int): Boolean = other == 1

                    fun hashCode(seed: Int): Int = seed + 1
                }

                class C : I

                fun probe(): String {
                    val c = C()
                    return c.toString("a") + " " + c.equals(1) + " " + c.hashCode(2)
                }
                """,
            )
        assertEquals("a! true 3", got, lua)
        assertContains(lua, "function C:toString_String(prefix)", message = "the overload is not one of Any's:\n$lua")
    }

    /** The `by` twin: `toString(prefix)` shares its name with Any's `toString()` in the supertype's slot space. */
    @Test
    fun `delegating an interface whose overload shares an Any member's name is refused`() {
        val thrown =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface I {
                        fun toString(prefix: String): String

                        fun name(): String
                    }

                    class Impl : I {
                        override fun toString(prefix: String): String = prefix + "?"

                        override fun name(): String = "impl"
                    }

                    class W(d: I) : I by d

                    fun probe(): String = W(Impl()).toString("a") + " " + W(Impl()).name()
                    """,
                    "Test.kt",
                )
            }
        assertContains(thrown.message.orEmpty(), "'toString' is overloaded in `I`")
    }

    /**
     * questkit's `objective`: an UNANNOTATED form beside `@NativeName` singles of the same Kotlin
     * name. Its base name is uncontested, so the library emits it plain — and a consumer that sees
     * only the compiled class calls it plain: the descriptor's own emission, never the by-name
     * classpath matcher's pick of a sibling's `@NativeName`.
     */
    @Test
    fun `a classpath consumer calls an unannotated member beside NativeName siblings by its own name`() {
        val librarySource = File("src/test/kotlin/overloadlib/OverloadLibrary.kt")
        val libraryLua = transpile(librarySource.readText(), "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import overloadlib.ObjectiveSpec
                import overloadlib.QuestModule

                class Briefing : QuestModule() {
                    fun build(): String =
                        objective("briefing", 1, "Hear io out", hook = "X") + "," +
                            objective(ObjectiveSpec("s")) + "," +
                            objective("i", ObjectiveSpec("t"))
                }

                fun probe(): String {
                    val b = Briefing()
                    val m = QuestModule()
                    val dotted = m.objective("dotted", 2, "t") + "," + m.objective(ObjectiveSpec("u"))
                    return b.build() + " " + dotted + " | " + b.log.joinToString(";") + " | " + m.log.joinToString(";")
                }
                """,
                "Consumer.kt",
            )
        val got = run(listOf(libraryLua, consumerLua))
        assertEquals(
            "plain,spec,idspec plain,spec | plain:briefing:1:Hear io out::X;spec:s;idspec:i | plain:dotted:2:t::;spec:u",
            got,
            "library:\n$libraryLua\nconsumer:\n$consumerLua",
        )
        assertContains(consumerLua, "self:objective(\"briefing\"", message = "the plain overload keeps its own name:\n$consumerLua")
        assertContains(consumerLua, "m:objective(\"dotted\"", message = "the dotted face keeps its own name:\n$consumerLua")
    }

    /** The source twin of the classpath shape: the annotated siblings declared first, the plain form last. */
    @Test
    fun `an unannotated member beside NativeName siblings keeps its own name on every face`() {
        val (lua, got) =
            probe(
                """
                import com.isycat.ktox.annotations.NativeName

                class Spec(val label: String)

                open class Module {
                    @NativeName("objective_spec")
                    fun objective(spec: Spec): String = "spec:" + spec.label

                    @NativeName("objective_id_spec")
                    fun objective(id: String, spec: Spec): String = "idspec:" + id

                    fun objective(id: String, kind: Int, text: String, target: String = "", hook: String = ""): String =
                        "plain:" + id + ":" + kind + ":" + hook
                }

                class Briefing : Module() {
                    fun build(): String = objective("b", 1, "t", hook = "X") + " " + objective(Spec("s")) + " " + objective("i", Spec("t"))
                }

                fun probe(): String = Briefing().build() + " " + Module().objective("d", 2, "t")
                """,
            )
        assertEquals("plain:b:1:X spec:s idspec:i plain:d:2:", got, lua)
        assertContains(lua, "self:objective(\"b\", 1, \"t\", nil, \"X\")", message = "the plain overload keeps its own name:\n$lua")
    }

    /**
     * A bare `::f` the frontend binds to an EXTENSION through the implicit `this` — the enclosing
     * class is of the receiver type, or the reference sits in an extension body — beside a
     * same-named member and a same-named top-level function. Kotlin binds the receiver: the value
     * is the extension's free face applied to `this`, never the member the class declares under
     * the name, and never a bare free name.
     */
    @Test
    fun `a bare reference to an extension through the implicit this takes the extension`() {
        val (lua, got) =
            probe(
                """
                open class Base

                fun Base.f(): String = "ext"

                fun f(x: Int): String = "top:" + x

                fun Base.g(x: Int): String = "gext:" + x

                class V : Base() {
                    fun f(s: String): String = "mem:" + s

                    fun own(): () -> String = ::f

                    fun ownMember(): (String) -> String = ::f

                    fun ownG(): (Int) -> String = ::g

                    fun ownTop(): (Int) -> String = ::f
                }

                class W : Base() {
                    fun own(): () -> String = ::f

                    fun ownTop(): (Int) -> String = ::f
                }

                fun Base.viaExt(): () -> String = ::f

                fun Base.viaExtG(): (Int) -> String = ::g

                fun probe(): String =
                    V().own()() + " " + V().ownMember()("a") + " " + V().ownG()(3) + " " + V().ownTop()(4) + " " +
                        W().own()() + " " + W().ownTop()(5) + " " + V().viaExt()() + " " + V().viaExtG()(6)
                """,
            )
        assertEquals("ext mem:a gext:3 top:4 ext top:5 ext gext:6", got, lua)
        assertContains(lua, "function V:own()\n    return function(...) return Base_f(self, ...) end", message = "the bound free face:\n$lua")
        assertContains(lua, "function V:ownTop()\n    return f", message = "the top-level function stays bare:\n$lua")
    }

    /**
     * A bare `::go` inside an INSTANCE-LIKE object (one with a supertype): its members define
     * colon, so the reference forwards with the object as receiver — a detached `Inst.go` handed
     * the object to `x` and shifted every argument by one.
     */
    @Test
    fun `a bare reference inside an instance-like object forwards with the object as receiver`() {
        val (lua, got) =
            probe(
                """
                open class Base

                object Inst : Base() {
                    fun go(x: Int): String = "ig" + x

                    fun ref(): (Int) -> String = ::go
                }

                fun probe(): String = Inst.ref()(1) + " " + Inst.go(2)
                """,
            )
        assertEquals("ig1 ig2", got, lua)
        assertContains(lua, "function Inst:ref()\n    return function(...) return Inst:go(...) end", message = "the reference forwards colon:\n$lua")
    }

    /** The other two faces of the same member: a member-imported bare `::go` and the explicit `Inst::go`. */
    @Test
    fun `an imported and an explicit reference to an instance-like object's member forward through the object`() {
        val (lua, got) =
            probe(
                """
                import Inst.go

                open class Base

                object Inst : Base() {
                    fun go(x: Int): String = "ig" + x
                }

                fun imported(): (Int) -> String = ::go

                fun explicit(): (Int) -> String = Inst::go

                fun probe(): String = imported()(3) + " " + explicit()(4)
                """,
            )
        assertEquals("ig3 ig4", got, lua)
    }

    /**
     * Every FACE a bare call to an INHERITED classpath member has takes the descriptor's name and
     * the receiver the frontend dispatched on: an object body (colon, the object being an instance
     * of its supertype), a bare `run` block and an `other.run` block (the class's own `this` and the
     * block's receiver, as Kotlin's innermost-receiver rule binds them), a local function, an
     * anonymous object, and the class body beside a same-named COMPANION overload. The by-name
     * walks over the enclosing declaration's supertypes handed every one of these whichever
     * `@NativeName` sibling the classpath listed first — `Q:objective_id_spec(...)` for the plain
     * form and for the spec form alike.
     */
    @Test
    fun `every bare face of an inherited classpath member takes the descriptor's name and receiver`() {
        val librarySource = File("src/test/kotlin/overloadlib/OverloadLibrary.kt")
        val libraryLua = transpile(librarySource.readText(), "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import overloadlib.ObjectiveSpec
                import overloadlib.QuestModule

                object Q : QuestModule() {
                    fun build(): String = objective("o", 1, "t") + "," + objective(ObjectiveSpec("s")) + "," + objective("i", ObjectiveSpec("u"))
                }

                interface Go {
                    fun go(): String
                }

                class Blocks : QuestModule() {
                    fun viaRun(): String = run { objective("r", 1, "t") + "," + objective(ObjectiveSpec("s")) }

                    fun viaOther(other: QuestModule): String = other.run { objective("x", 2, "t") + "," + objective(ObjectiveSpec("y")) }

                    fun viaLocal(): String {
                        fun loc(): String = objective("l", 1, "t") + "," + objective(ObjectiveSpec("m"))
                        return loc()
                    }

                    fun viaAnonymous(): Go =
                        object : QuestModule(), Go {
                            override fun go(): String = objective("a", 1, "t") + "," + objective(ObjectiveSpec("b")) + "," + log.joinToString(";")
                        }
                }

                class Statics : QuestModule() {
                    fun both(): String = objective(7) + "," + objective("c", 1, "t") + "," + objective(ObjectiveSpec("d"))

                    companion object {
                        fun objective(n: Int): String = "companion:" + n
                    }
                }

                fun probe(): String {
                    val b = Blocks()
                    val other = QuestModule()
                    return Q.build() + " " + b.viaRun() + " " + b.viaOther(other) + " " + b.viaLocal() + " " + b.viaAnonymous().go() + " " +
                        Statics().both() + " | " + Q.log.joinToString(";") + " | " + b.log.joinToString(";") + " | " + other.log.joinToString(";")
                }
                """,
                "Consumer.kt",
            )
        val diagnostics = "library:\n$libraryLua\nconsumer:\n$consumerLua"
        val got = runCatching { run(listOf(libraryLua, consumerLua)) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$diagnostics", it) }
        assertEquals(
            "plain,spec,idspec plain,spec plain,spec plain,spec plain,spec,plain:a:1:t::;spec:b companion:7,plain,spec" +
                " | plain:o:1:t::;spec:s;idspec:i | plain:r:1:t::;spec:s;plain:l:1:t::;spec:m | plain:x:2:t::;spec:y",
            got,
            diagnostics,
        )
        assertContains(consumerLua, "Q:objective(\"o\"", message = "the object body dispatches the plain form colon under its own name:\n$diagnostics")
        assertContains(consumerLua, "Q:objective_spec(", message = "the object body dispatches the spec form under its native name:\n$diagnostics")
        assertContains(consumerLua, "Statics.objective_Int(7)", message = "the companion overload is the class table's static:\n$diagnostics")
    }

    /**
     * A bare `::p` the frontend binds to an EXTENSION PROPERTY through the implicit `this` — beside
     * a same-named member property, and with none — is the extension's getter applied to `this`,
     * exactly as a bound extension FUNCTION reference is. It emitted the bare name before: a nil
     * call in lua, valid until it ran.
     */
    @Test
    fun `a bare reference to an extension property through the implicit this takes the extension`() {
        val (lua, got) =
            probe(
                """
                open class Base

                val Base.p: String
                    get() = "prop"

                class V : Base() {
                    val p: Int = 4

                    fun r(): () -> String = ::p
                }

                class W : Base() {
                    fun r(): () -> String = ::p
                }

                fun Base.viaExt(): () -> String = ::p

                fun probe(): String = V().r()() + " " + W().r()() + " " + V().viaExt()() + " " + V().p
                """,
            )
        assertEquals("prop prop prop 4", got, lua)
    }

    /**
     * A classpath callee's LAMBDA parameter is typed by the frontend — `pick(row) { r -> … }` binds
     * `r` to the `T` the jar's generic signature unifies — so a member read on it routes as it does
     * on any typed value; the declared-signature walk over the compiled method answers only for a
     * literal analysis never saw.
     */
    @Test
    fun `a classpath callee's lambda parameter is typed by the frontend`() {
        val librarySource = File("src/test/kotlin/overloadlib/OverloadLibrary.kt")
        val libraryLua = transpile(librarySource.readText(), "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import overloadlib.Choice
                import overloadlib.pick

                fun probe(): String = pick(Choice("a")) { c -> "picked:" + c.text } + " " + pick(3) { n -> "n:" + (n + 1) }
                """,
                "Consumer.kt",
            )
        val got = run(listOf(libraryLua, consumerLua))
        assertEquals("picked:a n:4", got, "library:\n$libraryLua\nconsumer:\n$consumerLua")
    }

    /**
     * The RESOLUTION shape of a classpath library: its sources are parsed into the consumer's
     * analysis session but never emitted — what the ktox-dota plugin does with a shared
     * subproject's sources (questkit to the lua module) — so the frontend hands back SOURCE
     * declarations for the classes the jar shape sees as compiled descriptors alone.
     */
    private fun transpileWithResolutionSources(
        source: String,
        fileName: String,
        resolutionSources: Map<String, String>,
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            val context = resolutionSources.map { (name, text) -> File(tempDir, name).apply { writeText(text) } }
            transpiler.transpile(file, allSourceFiles = listOf(file) + context)
        } finally {
            transpiler.close()
        }
    }

    private fun String.withoutRequires(): String =
        lineSequence().filterNot { it.trimStart().startsWith("require(") || it.trimStart().startsWith("ktox_require(") }.joinToString("\n")

    private val libraryText: String
        get() = File("src/test/kotlin/overloadlib/OverloadLibrary.kt").readText()

    private fun runOrFail(
        chunks: List<String>,
        diagnostics: String,
    ): String = runCatching { run(chunks) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$diagnostics", it) }

    private val handleConsumer =
        """
        import overloadlib.QuestModule

        class FirstDate : QuestModule() {
            private val briefing = questHandle("QUEST_BRIEFING", "Briefing")
            private val ice = questHandle("QUEST_ICE")

            init {
                briefing(hidden = true) {
                    objective("brief", 1, "t")
                }
                ice {
                    objective("ice", 2, "u")
                }
            }

            fun report(): String = briefing.defined + " " + ice.defined + " " + log.joinToString(";")
        }

        fun probe(): String = FirstDate().report()
        """

    /**
     * A bare call that INVOKES A PROPERTY through the implicit `this` — questkit's
     * `wingmanBriefing(hidden = true) { ... }` on a `questHandle(...)` val — is the property READ
     * followed by the handle class's own `invoke`, in the jar shape exactly as in the resolution
     * shape. Spelled as a METHOD of the module it handed `self` to `invoke` as its first
     * argument; bare, it was a nil global.
     */
    @Test
    fun `a bare invoke of a classpath handle property is the property read and its invoke in both shapes`() {
        val libraryLua = transpile(libraryText, "OverloadLibrary.kt")
        val jar = transpile(handleConsumer, "Consumer.kt")
        val resolution = transpileWithResolutionSources(handleConsumer, "Consumer.kt", mapOf("OverloadLibrary.kt" to libraryText))
        val expected = "QUEST_BRIEFING:false:false:true QUEST_ICE:false:false:false plain:brief:1:t::;plain:ice:2:u::"
        for ((shape, consumerLua) in listOf("jar" to jar, "resolution" to resolution)) {
            val diagnostics = "$shape shape\nlibrary:\n$libraryLua\nconsumer:\n$consumerLua"
            assertFalse(consumerLua.contains("self:briefing("), "the handle is a property, not a method ($shape shape):\n$diagnostics")
            assertFalse(consumerLua.contains("self:ice("), "the handle is a property, not a method ($shape shape):\n$diagnostics")
            assertContains(consumerLua, "self.briefing", message = "the property is read off the instance ($shape shape):\n$diagnostics")
            assertEquals(expected, runOrFail(listOf(libraryLua, consumerLua), diagnostics), diagnostics)
        }
        assertEquals(
            resolution.withoutRequires(),
            jar.withoutRequires(),
            "the jar shape emits what the resolution shape emits:\njar:\n$jar\nresolution:\n$resolution",
        )
    }

    /**
     * A bare call the frontend binds to an INHERITED member is that member, whatever same-named
     * object function the file imports: Kotlin scopes the implicit receiver's members ahead of an
     * explicit import. The by-name walk over the imports handed the call to the import; the
     * import binds only where no `this` in scope has the member.
     */
    @Test
    fun `a bare call bound to an inherited member is never handed to a same-named member import`() {
        val libraryLua = transpile(libraryText, "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                package p

                import overloadlib.QuestModule
                import p.Reg.objective

                object Reg {
                    fun objective(id: String, kind: Int, textToken: String): String = "reg:" + id
                }

                class C : QuestModule() {
                    fun go(): String = objective("o", 1, "t")
                }

                fun viaImport(): String = objective("top", 1, "t")

                fun probe(): String {
                    val c = C()
                    return c.go() + " " + viaImport() + " " + c.log.joinToString(";")
                }
                """,
                "Consumer.kt",
            )
        val diagnostics = "library:\n$libraryLua\nconsumer:\n$consumerLua"
        assertContains(consumerLua, "self:objective(\"o\"", message = "the inherited member wins over the import:\n$diagnostics")
        assertContains(consumerLua, "Reg.objective(\"top\"", message = "the member import binds where no this has the member:\n$diagnostics")
        assertEquals("plain reg:top plain:o:1:t::", runOrFail(listOf(libraryLua, consumerLua), diagnostics), diagnostics)
    }

    /**
     * A bare member call bound through an OUTER receiver — the enclosing class's `this` from
     * inside an anonymous object's member, or a lambda in it — reaches the outer instance: the
     * object captures it where it is created. It emitted a bare global before (nil at the call).
     */
    @Test
    fun `a bare member call bound through an outer receiver reaches the outer instance from an anonymous object`() {
        val libraryLua = transpile(libraryText, "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import overloadlib.ObjectiveSpec
                import overloadlib.QuestModule

                interface Go {
                    fun go(): String
                }

                class Outer : QuestModule() {
                    fun viaObject(): String {
                        val o = object {
                            fun x(): String = objective("x", 1, "t") + "," + objective(ObjectiveSpec("xs"))
                        }
                        return o.x()
                    }

                    fun viaTyped(): Go =
                        object : Go {
                            override fun go(): String = objective("g", 2, "t") + "," + objective(ObjectiveSpec("gs"))
                        }

                    fun viaLambdaInObject(): String {
                        val o = object {
                            fun x(): String = listOf(1, 2).map { objective("m", it, "t") }.joinToString("+")
                        }
                        return o.x()
                    }
                }

                fun probe(): String {
                    val outer = Outer()
                    return outer.viaObject() + " " + outer.viaTyped().go() + " " + outer.viaLambdaInObject() + " " + outer.log.joinToString(";")
                }
                """,
                "Consumer.kt",
            )
        val diagnostics = "library:\n$libraryLua\nconsumer:\n$consumerLua"
        assertFalse(consumerLua.contains("return objective("), "no bare global call may remain:\n$diagnostics")
        assertEquals(
            "plain,spec plain,spec plain+plain plain:x:1:t::;spec:xs;plain:g:2:t::;spec:gs;plain:m:1:t::;plain:m:2:t::",
            runOrFail(listOf(libraryLua, consumerLua), diagnostics),
            diagnostics,
        )
    }

    /**
     * A bare member call bound through an OUTER BLOCK's receiver — `v.run { other.run { chooses("x") } }`
     * where only `v` has the member — has no `this` at the call that spells it and no capture the
     * emitters make: refused loudly, naming the shape, never a bare global.
     */
    @Test
    fun `a bare member call bound through an outer block's receiver is refused loudly`() {
        val thrown =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import overloadlib.Pair2
                    import overloadlib.Voice

                    class Nested {
                        fun viaBlocks(): String {
                            val v = Voice()
                            return v.run { Pair2().run { chooses("x") } }
                        }
                    }

                    fun probe(): String = Nested().viaBlocks()
                    """,
                    "Consumer.kt",
                )
            }
        val message = thrown.message.orEmpty()
        assertTrue("chooses" in message && "outer" in message.lowercase(), "the refusal names the call and the shape: $message")
    }

    /**
     * A bound member the frontend answers for keeps its route beside every same-named claimant the
     * by-name passes know: a member-imported classpath object function, a stdlib function of the
     * name (`maxOf`), and a top-level extern binding. The member is called, as the frontend bound
     * it; the import, the stdlib lowering and the binding answer only where no `this` has the member.
     */
    @Test
    fun `a bound uncontested member beside a same-named import, stdlib function and extern binding still calls the member`() {
        val libraryLua = transpile(libraryText, "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import overloadlib.QuestModule
                import overloadlib.Registry.objective

                open class Calc {
                    fun maxOf(a: Int, b: Int): String = "member-max:" + a + "/" + b

                    fun thing(x: Int): String = "member-thing:" + x
                }

                @NativeName("EngineThing")
                external fun thing(x: Int): String

                class Beside : Calc() {
                    fun go(): String = maxOf(1, 2) + " " + thing(3)
                }

                class Imported : QuestModule() {
                    fun go(): String = objective("o", 1, "t")
                }

                fun viaImport(): String = objective("top", 2, "u")

                fun probe(): String = Beside().go() + " " + Imported().go() + " " + viaImport() + " " + thing(4)
                """,
                "Consumer.kt",
            )
        val prelude = "EngineThing = function(x) return \"engine:\" .. tostring(x) end"
        val diagnostics = "library:\n$libraryLua\nconsumer:\n$consumerLua"
        assertContains(consumerLua, "self:maxOf(1, 2)", message = "the member of the stdlib's name is the member:\n$diagnostics")
        assertContains(consumerLua, "self:thing(3)", message = "the member of the binding's name is the member:\n$diagnostics")
        assertContains(consumerLua, "self:objective(\"o\"", message = "the member of the import's name is the member:\n$diagnostics")
        assertContains(consumerLua, "Registry.objective(\"top\"", message = "the import binds at the top level:\n$diagnostics")
        assertContains(consumerLua, "EngineThing(4)", message = "the binding binds at the top level:\n$diagnostics")
        assertEquals(
            "member-max:1/2 member-thing:3 plain registry:top:2:u engine:4",
            runOrFail(listOf(prelude, libraryLua, consumerLua), diagnostics),
            diagnostics,
        )
    }

    /**
     * A bare call to a classpath EXTENSION overload set through the class's own `this` — the
     * only face `topLevelEmission` has no answer for — takes the overload the frontend bound, as
     * the dotted face and a top-level call do.
     */
    @Test
    fun `a bare call to a classpath extension overload set through the class's own this takes the frontend's overload`() {
        val libraryLua = transpile(libraryText, "OverloadLibrary.kt")
        val consumerLua =
            transpile(
                """
                import overloadlib.QuestModule
                import overloadlib.decorate

                class Deco : QuestModule() {
                    fun bare(): String = decorate(1) + "," + decorate("s")

                    fun dotted(): String = this.decorate(2) + "," + this.decorate("t")
                }

                fun probe(): String = Deco().bare() + " " + Deco().dotted() + " " + QuestModule().decorate(3) + "," + QuestModule().decorate("u")
                """,
                "Consumer.kt",
            )
        val diagnostics = "library:\n$libraryLua\nconsumer:\n$consumerLua"
        assertEquals(
            "ext-int:1,ext-str:s ext-int:2,ext-str:t ext-int:3,ext-str:u",
            runOrFail(listOf(libraryLua, consumerLua), diagnostics),
            diagnostics,
        )
    }
}
