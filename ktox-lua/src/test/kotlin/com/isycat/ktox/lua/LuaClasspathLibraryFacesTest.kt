package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * A consumer transpiled against a compiled library that carries NO `@file:KtoxLibrarySource`
 * marker — the shape of a shared module built with `treatAllAsLibrarySource = true`
 * (roshandatingsim's questkit) — routes every extension call, every property read and every
 * interface membership by the descriptors the frontend hands back: the free face the library
 * emitted (receiver prefix, name, overload suffix), the accessor it wrote for a getter-backed
 * property, the interface list its `is` checks consult. Each shape runs under LuaJ beside the
 * library's own emitted output, in the jar shape and the resolution shape alike, because the
 * misroutes were silent: a bare free call nobody defines, a field read answering nil.
 */
class LuaClasspathLibraryFacesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-classpath-library-faces").toFile()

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

    /** The RESOLUTION shape: the library's sources parsed into the consumer's session, never emitted. */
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

    private fun run(
        chunks: List<String>,
        entry: String = "probe",
    ): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        LuaTestRuntime.installRequire(globals)
        chunks.forEachIndexed { i, chunk -> globals.load(chunk, "@Chunk$i.lua").call() }
        return globals.get(entry).call().tojstring()
    }

    private fun runOrFail(
        chunks: List<String>,
        diagnostics: String,
    ): String = runCatching { run(chunks) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$diagnostics", it) }

    private val libraryText: String
        get() = File("src/test/kotlin/overloadlib2/QuestLibrary.kt").readText()

    private val libraryLua: String by lazy { transpile(libraryText, "QuestLibrary.kt") }

    /** The consumer in the JAR shape (alone against the compiled classes) and the RESOLUTION shape. */
    private fun bothShapes(consumer: String): List<Pair<String, String>> =
        listOf(
            "jar" to transpile(consumer, "Consumer.kt"),
            "resolution" to transpileWithResolutionSources(consumer, "Consumer.kt", mapOf("QuestLibrary.kt" to libraryText)),
        )

    private fun assertShapes(
        consumer: String,
        expected: String,
        emitted: List<String>,
        neverEmitted: List<String> = emptyList(),
    ) {
        for ((shape, consumerLua) in bothShapes(consumer)) {
            val diagnostics = "$shape shape\nlibrary:\n$libraryLua\nconsumer:\n$consumerLua"
            for (face in emitted) assertContains(consumerLua, face, message = "the library's face `$face` ($shape shape):\n$diagnostics")
            for (face in neverEmitted) assertFalse(consumerLua.contains(face), "never `$face` ($shape shape):\n$diagnostics")
            assertEquals(expected, runOrFail(listOf(libraryLua, consumerLua), diagnostics), diagnostics)
        }
    }

    /**
     * A classpath EXTENSION the frontend bound is its descriptor's free face — the receiver's
     * prefix, the name and the overload suffix the library emitted under — on the infix face, the
     * dotted face, chained on another extension's result, and on a String receiver (the
     * language's own `string_` prefix). The by-name maps admitted a jar's extensions only under
     * the `@file:KtoxLibrarySource` marker, so a marker-free library's calls emitted the bare
     * source name: `says(scope, "hello")`, a nil global.
     */
    @Test
    fun `a classpath extension without a library marker routes by its descriptor on every face`() {
        assertShapes(
            """
            import overloadlib2.PlayerVoice2
            import overloadlib2.QuestDef2
            import overloadlib2.SpeakerRef
            import overloadlib2.chooses
            import overloadlib2.completes
            import overloadlib2.goesTo
            import overloadlib2.says
            import overloadlib2.showWhen
            import overloadlib2.signals
            import overloadlib2.sound

            fun probe(): String {
                val wisp = SpeakerRef("wisp")
                val player = PlayerVoice2()
                val q = QuestDef2("grove")
                val step = (wisp says "hello") sound "wisp_laugh"
                val step2 = wisp.says { "late" }.sound(4)
                val row = (player chooses "Okay") signals "hookA"
                val row2 = player.chooses { "Fn" }.signals(9)
                val choice = "Ask for advice".goesTo("advice").showWhen(true) completes q
                return step.speaker + ":" + step.text + ":" + step.clip + " " + step2.text + ":" + step2.extra + " " +
                    row.text + ":" + row.signal + " " + row2.text + ":" + row2.signal + " " +
                    choice.label + ">" + choice.target + ":" + choice.shown + ":" + choice.completes + " " +
                    player.log.joinToString(";")
            }
            """,
            expected = "wisp:hello:wisp_laugh late:4 Okay:hookA Fn:n9 Ask for advice>advice:true:grove text:Okay;fn:Fn",
            emitted =
                listOf(
                    "SpeakerRef_says_String(",
                    "SpeakerRef_says_Fn0(",
                    "Step_sound_String(",
                    "Step_sound_Int(",
                    "PlayerVoice2_chooses_String(",
                    "PlayerVoice2_chooses_Fn0(",
                    "Row_signals_String(",
                    "Row_signals_Int(",
                    "string_goesTo(",
                    "Choice_showWhen(",
                    "Choice_completes(",
                ),
        )
    }

    /**
     * A classpath PROPERTY the frontend bound reads the way the library emitted it: an ACCESSOR
     * call for a getter-backed member of a class and of an object — dotted, through a chain and
     * through a safe call — and a FIELD for a plain one. The by-name classpath route found no
     * `@NativeName` and read every one as a field: nil.
     */
    @Test
    fun `a classpath property without a library marker reads through the accessor its descriptor declares`() {
        assertShapes(
            """
            import overloadlib2.PlayerVoice2
            import overloadlib2.QuestDef2
            import overloadlib2.QuestKit2
            import overloadlib2.Sequence
            import overloadlib2.SequenceScope
            import overloadlib2.SpeakerScope

            class Holder2(
                val groveQuest: QuestDef2,
            )

            fun probe(): String {
                val scope = SequenceScope(PlayerVoice2())
                val q = QuestDef2("grove")
                val h = Holder2(q)
                val before = h.groveQuest.isResolved
                q.done = true
                val hint = Sequence("h1")
                val maybe: QuestDef2? = q
                val none: QuestDef2? = null
                return scope.speaker.name + " " + before + "/" + h.groveQuest.isResolved + " " + q.label + " " + hint.id + " " +
                    hint.describe() + " " + SpeakerScope("tinker").greetPrompt + " " + QuestKit2.quests.joinToString("+") + " " +
                    QuestKit2.stamp + " " + scope.counter + " " + (maybe?.label ?: "-") + " " + (none?.label ?: "-")
            }
            """,
            expected = "wisp false/true quest:grove h1 seq:h1 greet:tinker grove+fountain kit 3 quest:grove -",
            emitted = listOf(":getSpeaker()", ":getIsResolved()", ":getLabel()", ":getId()", ":getGreetPrompt()", "QuestKit2.getQuests()", "QuestKit2.stamp", "scope.counter"),
            neverEmitted = listOf(".isResolved", ".greetPrompt", "QuestKit2.quests"),
        )
    }

    /**
     * A consumer class implementing a classpath INTERFACE records the membership its `is` checks
     * consult — the library's own `x is Hook` included. The source-only walk over the supertype
     * list dropped a classpath interface, so `__ktox_interfaces` was never written and the
     * library's check answered false for the very class written to satisfy it.
     */
    @Test
    fun `a class implementing a classpath interface records the membership`() {
        assertShapes(
            """
            import overloadlib2.Hook
            import overloadlib2.isHook
            import overloadlib2.runHook

            class Consumer : Hook {
                override fun fire(): String = "fired"
            }

            class Plain

            fun probe(): String = runHook(Consumer()) + ":" + isHook(Consumer()) + ":" + isHook(Plain())
            """,
            expected = "fired:true:false",
            emitted = listOf("Consumer.__ktox_interfaces = {\"Hook\"}"),
        )
    }

    /**
     * The invoke faces on the classpath: an EXTENSION `operator fun invoke` from the jar called
     * through a local is the extension's free face (`Voice2_invoke(v, 5)` — the plain `v(5)` was
     * "attempt to call a table"), and a consumer's override of a library interface's `operator fun
     * invoke`, written without repeating the keyword, still rides `__call` — for the local's bare
     * call, the interface-typed call and the library's own `h(7)`.
     */
    @Test
    fun `the invoke faces on the classpath ride the extension's free face and the override's __call`() {
        assertShapes(
            """
            import overloadlib2.Handler
            import overloadlib2.Voice2
            import overloadlib2.callHandler
            import overloadlib2.invoke

            class Hl : Handler {
                override fun invoke(x: Int): String = "hl:" + x
            }

            fun probe(): String {
                val v = Voice2("v")
                val hl = Hl()
                val h: Handler = Hl()
                return v(5) + " " + hl(3) + " " + h(4) + " " + callHandler(Hl())
            }
            """,
            expected = "voice:v:5 hl:3 hl:4 hl:7",
            emitted = listOf("Voice2_invoke(v, 5)", "Hl.__call"),
        )
    }

    /**
     * The questkit shape entire: a receiver lambda whose bare `speaker says "inner"` binds the
     * scope's getter-backed property and the library's infix extension; the same read and call
     * spelled explicitly; and the interface membership, all in one consumer.
     */
    @Test
    fun `the questkit dialog shape runs from the jar as it runs from the sources`() {
        assertShapes(
            """
            import overloadlib2.Hook
            import overloadlib2.PlayerVoice2
            import overloadlib2.SequenceScope
            import overloadlib2.isHook
            import overloadlib2.says
            import overloadlib2.sequence
            import overloadlib2.sound

            class Consumer : Hook {
                override fun fire(): String = "fired"
            }

            fun probe(): String {
                val scope = SequenceScope(PlayerVoice2())
                val inner = sequence(scope) { speaker says "inner" }
                val outer = (scope.speaker says "hello") sound "wisp_laugh"
                return inner.speaker + ":" + inner.text + " " + outer.text + ":" + outer.clip + " " + isHook(Consumer())
            }
            """,
            expected = "wisp:inner hello:wisp_laugh true",
            emitted = listOf("SpeakerRef_says_String(", ":getSpeaker()", "Step_sound_String("),
        )
    }

    /**
     * A classpath library ktox emitted NOTHING for — its archive carries no symbol index — TYPES a
     * foreign object, and every face of it is read as one: its getter-backed property is a FIELD,
     * its var is assigned as a field, and the interface it declares is nobody's recorded
     * membership. This is the panorama layout DSL's `Panel` over the engine's own panel: reading
     * it the way an EMITTED class is read calls `getActualuiscale_x()` on an object that has only
     * fields, and answers nil. The object here is written by hand, as the engine's is.
     */
    @Test
    fun `a classpath shape over a foreign object is read as fields, never as ktox emitted it`() {
        val consumer =
            transpile(
                """
                import nativeshapelib.NativeFace
                import nativeshapelib.NativeShape

                external val nativePanel: NativeShape

                class Marked : NativeFace

                fun probe(): String {
                    nativePanel.slot = 3
                    return nativePanel.computed + ":" + nativePanel.slot + ":" + (Marked() != null)
                }
                """,
                "NativeConsumer.kt",
            )
        assertFalse(consumer.contains("getComputed"), "the engine's object answers no accessor:\n" + consumer)
        assertFalse(consumer.contains("setSlot"), "nor a setter:\n" + consumer)
        assertFalse(consumer.contains("__ktox_interfaces"), "and no membership is recorded for its face:\n" + consumer)
        val got =
            runOrFail(
                listOf("nativePanel = { computed = \"reads\", slot = 0 }", consumer),
                consumer,
            )
        assertEquals("reads:3:true", got)
    }

    /**
     * The shapes a jar's consumer meets beside the plain calls: an extension PROPERTY, a callable reference to an
     * overloaded extension, an extension `invoke` through a dotted property, a function-typed property called dotted,
     * and an extension on a generic receiver.
     */
    @Test
    fun `the remaining library shapes run from the jar as they run from the sources`() {
        val cases =
            listOf(
                Triple("extension property", "SpeakerRef(\"w\").shout + \"b\".quoted", "w!<b>"),
                Triple("callable reference", "listOf(\"a\", \"b\").map(SpeakerRef(\"w\")::says).joinToString { it.text }", "a, b"),
                Triple("dotted extension invoke", "Booth(Voice2(\"v\")).voice(5)", "voice:v:5"),
                Triple("function-typed properties", "Buttons({ \"p\" + it }).let { it.onPress(3) + it.label(\"x\") + it.onPress.invoke(4) }", "p3label:xp4"),
                Triple("generic receiver", "Crate(5).opened() + (Crate(\"a\") with2 \"b\")", "open:5with:ab"),
            )
        val failures =
            cases.mapNotNull { (what, expression, expected) ->
                runCatching {
                    assertShapes(
                        """
                        import overloadlib2.*

                        fun probe(): String = $expression
                        """,
                        expected = expected,
                        emitted = emptyList(),
                    )
                }.exceptionOrNull()?.let { "$what: ${it.message}" }
            }
        assertEquals(emptyList(), failures, failures.joinToString("\n\n"))
    }
}
