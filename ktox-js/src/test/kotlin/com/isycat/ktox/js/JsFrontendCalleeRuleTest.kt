package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * THE RULE, executed: a call the frontend bound to a PROGRAM declaration — a member, a top-level
 * function, an extension, an `operator fun invoke` reached through a value; declared in source or
 * compiled onto the classpath — is named and routed by that descriptor, and never by whatever else
 * in scope happens to share its name. Every face here runs under node beside the same-named
 * claimants the by-name passes know — a member import, a standard library function, an extern
 * binding, a companion member, an unrelated extension — because each misroute is valid JS that
 * runs the wrong body, or a TypeError at the first call.
 */
class JsFrontendCalleeRuleTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-frontend-callee-rule").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(
        source: String,
        fileName: String,
    ): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /**
     * The RESOLUTION shape of a classpath library: its sources are parsed into the consumer's
     * analysis session but never emitted — what the ktox-dota plugin does with a shared
     * subproject's sources.
     */
    private fun transpileWithResolutionSources(
        source: String,
        fileName: String,
        resolutionSources: Map<String, String>,
    ): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            val context = resolutionSources.map { (name, text) -> File(tempDir, name).apply { writeText(text) } }
            transpiler.transpile(file, allSourceFiles = listOf(file) + context)
        } finally {
            transpiler.close()
        }
    }

    private fun assertRuns(
        chunks: List<String>,
        expected: String,
        diagnostics: String = chunks.joinToString("\n"),
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" +
                chunks.joinToString("\n") + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "frontend-callee-rule.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$diagnostics")
    }

    private val libraryText: String
        get() = File("src/test/kotlin/overloadlib/OverloadLibrary.kt").readText()

    private val enginePrelude = "globalThis.EngineThing = (x) => \"engine:\" + x;"

    /**
     * A bare call THROUGH A VALUE — a local holding a class with `operator fun invoke` — is that
     * value's call, as the frontend bound it (`RESOLVED_CALLEE` = the class's `invoke`, reached
     * through the local). The by-name passes keyed on the VALUE's name handed it to a same-named
     * member import (`Reg.d(3)` ran the import's body), renamed it onto a same-named extern
     * binding (`EngineThing(4)`), and classified it as the standard library's scope function.
     */
    @Test
    fun `a bare call through a value is the value's invoke beside every same-named claimant`() {
        val js =
            transpile(
                """
                package p

                import com.isycat.ktox.annotations.NativeName
                import p.Reg.d

                object Reg {
                    fun d(x: Int): String = "reg:" + x
                }

                class Doubler {
                    operator fun invoke(x: Int): String = "dbl:" + (x * 2)
                }

                @NativeName("EngineThing")
                external fun thing(x: Int): String

                class Holder {
                    fun viaLocalBesideCompanion(): String {
                        val d = Doubler()
                        return d(3)
                    }

                    companion object {
                        fun d(x: Int): String = "comp:" + x
                    }
                }

                fun viaImport(): String = d(5)

                fun viaExtern(): String = thing(6)

                fun probe(): String {
                    val d = Doubler()
                    val also = Doubler()
                    val run: Doubler = Doubler()
                    val thing = Doubler()
                    return d(3) + " " + also(1) + " " + run(2) + " " + thing(4) + " " + Holder().viaLocalBesideCompanion() + " " +
                        Holder.d(7) + " " + viaImport() + " " + viaExtern()
                }
                """,
                "Test.kt",
            )
        assertFalse(js.contains("Reg.d(3)"), "the local's invoke is never the import's:\n$js")
        assertFalse(js.contains("EngineThing(4)"), "the local's invoke is never the binding's:\n$js")
        assertContains(js, "Reg.d(5)", message = "the import binds where no local holds the name:\n$js")
        assertContains(js, "EngineThing(6)", message = "the binding binds where no local holds the name:\n$js")
        assertRuns(listOf(enginePrelude, js), "dbl:6 dbl:2 dbl:4 dbl:8 dbl:6 comp:7 reg:5 engine:6", js)
    }

    private val scopedCalls =
        """
        fun probe(): String {
            val s = Scoped()
            val maybe: Scoped? = Scoped()
            val none: Scoped? = null
            return s.let(2) + " " + s.apply("a") + " " + s.also("b") + " " + s.run("c") + " " + s.with("d") + " " +
                s.map(4) + " " + s.first() + " " + s.remove(5) + " | " +
                (maybe?.let(3) ?: "-") + " " + (maybe?.map(6) ?: "-") + " " + (none?.remove(1) ?: "-") + " | " +
                s.chain().let(7) + " " + Scoped().chain().chain().map(8) + " " + s.chain().first()
        }
        """

    private val scopedExpected = "let:2 apply:a also:b run:c with:d map:4 first remove:5 | let:3 map:6 - | let:7 map:8 first"

    /**
     * A dotted call the frontend bound to an UNCONTESTED member of a classpath class — one named
     * as the standard library's `let`, `apply`, `map`, `remove`… — is that member, `s.let(2)`.
     * The by-name classification claimed the name for the stdlib lowering because no SOURCE
     * symbol answered for the compiled receiver.
     */
    @Test
    fun `a dotted call to an uncontested classpath member keeps the member beside the stdlib lowerings`() {
        val libraryJs = transpile(libraryText, "OverloadLibrary.kt")
        val consumerJs = transpile("import overloadlib.Scoped\n" + scopedCalls, "Consumer.kt")
        val diagnostics = "library:\n$libraryJs\nconsumer:\n$consumerJs"
        assertContains(consumerJs, "s.let(2)", message = "the member is called as the member:\n$diagnostics")
        assertContains(consumerJs, "s.map(4)", message = "the member is called as the member:\n$diagnostics")
        assertRuns(listOf(libraryJs, consumerJs), scopedExpected, diagnostics)
    }

    /** The source twin: the same class declared beside its caller. */
    @Test
    fun `a dotted call to an uncontested source member keeps the member beside the stdlib lowerings`() {
        val js =
            transpile(
                """
                class Scoped {
                    fun let(n: Int): String = "let:" + n

                    fun apply(tag: String): String = "apply:" + tag

                    fun also(tag: String): String = "also:" + tag

                    fun run(tag: String): String = "run:" + tag

                    fun with(tag: String): String = "with:" + tag

                    fun map(x: Int): String = "map:" + x

                    fun first(): String = "first"

                    fun remove(x: Int): String = "remove:" + x

                    fun chain(): Scoped = this
                }
                """ + scopedCalls,
                "Test.kt",
            )
        assertContains(js, "s.let(2)", message = "the member is called as the member:\n$js")
        assertRuns(listOf(js), scopedExpected, js)
    }

    private val extensionConsumer =
        """
        import overloadlib.Choice
        import overloadlib.PlayerVoice
        import overloadlib.QuestModule
        import overloadlib.chooses
        import overloadlib.decorate

        fun String.decorate(x: Int): String = "str-deco:" + this + x

        fun String.chooses(text: String): String = "str-chooses:" + this + text

        fun probe(): String {
            val m = QuestModule()
            val v = PlayerVoice()
            val a = Choice("a")
            val r1 = m.decorate(1) + "," + m.decorate("s")
            val r2 = (v chooses "Okay") + "," + (v chooses { "Late" }) + "," + (v chooses a) + "," +
                v.chooses("Dot") + "," + v.chooses { "DotFn" } + "," + v.chooses(Choice("b"))
            return r1 + " " + r2 + " " + "q".decorate(2) + " " + "w".chooses("x") + " | " + v.log.joinToString(";")
        }
        """

    /**
     * A call the frontend bound to a CLASSPATH extension overload set takes its descriptor's free
     * face — the receiver base, the emitted name and the overload suffix the library emitted
     * under — with an unrelated same-named SOURCE extension in scope, in the jar shape and in the
     * resolution shape alike, infix and dotted. The by-name arbitration over every declaration of
     * the name chose among the source set and stamped no suffix: a name nobody emits.
     */
    @Test
    fun `a classpath extension overload set routes by its descriptor beside an unrelated same-named source extension`() {
        val libraryJs = transpile(libraryText, "OverloadLibrary.kt")
        val jar = transpile(extensionConsumer, "Consumer.kt")
        val resolution = transpileWithResolutionSources(extensionConsumer, "Consumer.kt", mapOf("OverloadLibrary.kt" to libraryText))
        assertContains(libraryJs, "QuestModule_N_ext_decorate_Int(", message = "the library emits the Int overload suffixed:\n$libraryJs")
        assertContains(libraryJs, "PlayerVoice_N_ext_chooses_Fn0(", message = "the library emits the lambda overload suffixed:\n$libraryJs")
        val expected = "ext-int:1,ext-str:s text,fn,row,text,fn,row str-deco:q2 str-chooses:wx | text:Okay;fn:Late;row:a;text:Dot;fn:DotFn;row:b"
        for ((shape, consumerJs) in listOf("jar" to jar, "resolution" to resolution)) {
            val diagnostics = "$shape shape\nlibrary:\n$libraryJs\nconsumer:\n$consumerJs"
            assertContains(consumerJs, "QuestModule_N_ext_decorate_Int(m, 1)", message = "the Int overload's face ($shape shape):\n$diagnostics")
            assertContains(consumerJs, "QuestModule_N_ext_decorate_String(m, \"s\")", message = "the String overload's face ($shape shape):\n$diagnostics")
            assertContains(consumerJs, "PlayerVoice_N_ext_chooses_String(v, \"Okay\")", message = "the infix String overload's face ($shape shape):\n$diagnostics")
            assertContains(consumerJs, "PlayerVoice_N_ext_chooses_Choice(v, a)", message = "the infix Choice overload's face ($shape shape):\n$diagnostics")
            assertContains(consumerJs, "PlayerVoice_N_ext_chooses_Fn0(v, ", message = "the lambda overload's face ($shape shape):\n$diagnostics")
            assertRuns(listOf(libraryJs, consumerJs), expected, diagnostics)
        }
    }

    /**
     * THE RULE's pin: under ONE name, `also`, every claimant the by-name passes know is in scope
     * at once — a member import (`Reg.also(Int)`), the standard library's scope function, an
     * extern binding (`also(String)`), a top-level function (`also(Int, Int)`), an unrelated
     * extension (`Other.also`), an extension on the class itself (`infix Host.also(Boolean)`), a
     * companion overload (`also(Int, Int, Int)`) and a classpath member (`Scoped.also`) — and
     * every call face runs the callee the frontend bound: bare member, bare top-level, bare
     * through a value, property invoke bare and dotted, bare extern, bare companion, dotted
     * companion, dotted member uncontested and contested, dotted classpath member, safe call,
     * infix extension, dotted extension, unrelated extension, callable reference, member import,
     * extern, and the standard library's own `also { }` beside the member of its name.
     */
    @Test
    fun `every call face takes the frontend's callee beside every same-named claimant`() {
        val libraryJs = transpile(libraryText, "OverloadLibrary.kt")
        val consumerJs = transpile(everyFace, "Consumer.kt")
        val prelude = "globalThis.EngineAlso = (s) => \"engine:\" + s;"
        assertRuns(listOf(prelude, libraryJs, consumerJs), everyFaceExpected, "library:\n$libraryJs\nconsumer:\n$consumerJs")
    }

    private val everyFace =
        """
        package p

        import com.isycat.ktox.annotations.NativeName
        import overloadlib.Scoped
        import p.Reg.also

        object Reg {
            fun also(x: Int): String = "import:" + x
        }

        @NativeName("EngineAlso")
        external fun also(s: String): String

        fun also(x: Int, y: Int): String = "top:" + x + "/" + y

        class Other

        fun Other.also(x: Int): String = "other-ext:" + x

        class Doubler {
            operator fun invoke(x: Int): String = "dbl:" + (x * 2)
        }

        class Plain {
            fun also(x: Int): String = "plain:" + x
        }

        open class Host {
            val handle = Doubler()

            fun also(x: Int): String = "member:" + x

            fun bareMember(): String = also(7)

            fun bareTop(): String = also(1, 2)

            fun bareThroughValue(): String {
                val also = Doubler()
                return also(4)
            }

            fun propertyInvoke(): String = handle(5)

            fun bareExtern(): String = also("e")

            fun bareCompanion(): String = also(1, 2, 3)

            companion object {
                fun also(x: Int, y: Int, z: Int): String = "companion:" + x + y + z
            }
        }

        class Sub : Host() {
            fun also(s: String): String = "sub:" + s
        }

        infix fun Host.also(b: Boolean): String = "host-ext:" + b

        fun probe(): String {
            val h = Host()
            val s = Sub()
            val sc = Scoped()
            val maybe: Host? = Host()
            val ref: (Int) -> String = h::also
            return h.bareMember() + " " + h.bareTop() + " " + h.bareThroughValue() + " " + h.propertyInvoke() + " " +
                h.bareExtern() + " " + h.bareCompanion() + " " + Host.also(1, 2, 3) + " " + h.also(8) + " " + Plain().also(2) + " " +
                s.also(1) + "," + s.also("x") + " " + sc.also("c") + " " + (maybe?.also(6) ?: "-") + " " +
                (h also true) + " " + h.also(false) + " " + Other().also(2) + " " + ref(9) + " " +
                also(3) + " " + also("z") + " " + also(4, 5) + " " + h.handle(5) + " " + Plain().also { }.also(3)
        }
        """

    private val everyFaceExpected =
        "member:7 top:1/2 dbl:8 dbl:10 engine:e companion:123 companion:123 member:8 plain:2 member:1,sub:x also:c member:6 " +
            "host-ext:true host-ext:false other-ext:2 member:9 import:3 engine:z top:4/5 dbl:10 plain:3"
}
