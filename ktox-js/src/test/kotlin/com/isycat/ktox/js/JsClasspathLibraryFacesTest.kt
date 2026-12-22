package com.isycat.ktox.js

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
 * interface membership by the descriptors the frontend hands back: the scoped free face the
 * library emitted (receiver, name, overload suffix), the accessor it wrote for a getter-backed
 * property, the interface list its `is` checks consult. Each shape runs on V8 beside the
 * library's own emitted output, in the jar shape and the resolution shape alike, because the
 * misroutes were silent: a bare free call nobody defines, a field read answering undefined.
 */
class JsClasspathLibraryFacesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-classpath-library-faces").toFile()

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

    /** The RESOLUTION shape: the library's sources parsed into the consumer's session, never emitted. */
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
        diagnostics: String,
    ) {
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" +
                chunks.joinToString("\n") + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}\n$diagnostics")
    }

    private val libraryText: String
        get() = File("src/test/kotlin/overloadlib2/QuestLibrary.kt").readText()

    private val libraryJs: String by lazy { transpile(libraryText, "QuestLibrary.kt") }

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
        for ((shape, consumerJs) in bothShapes(consumer)) {
            val diagnostics = "$shape shape\nlibrary:\n$libraryJs\nconsumer:\n$consumerJs"
            for (face in emitted) assertContains(consumerJs, face, message = "the library's face `$face` ($shape shape):\n$diagnostics")
            for (face in neverEmitted) assertFalse(consumerJs.contains(face), "never `$face` ($shape shape):\n$diagnostics")
            assertRuns(listOf(libraryJs, consumerJs), expected, diagnostics)
        }
    }

    /**
     * A classpath EXTENSION the frontend bound is its descriptor's scoped free face — the
     * receiver, the name and the overload suffix the library emitted under — on the infix face,
     * the dotted face, chained on another extension's result, and on a String receiver. The
     * by-name maps admitted a jar's extensions only under the `@file:KtoxLibrarySource` marker,
     * so a marker-free library's calls emitted the bare source name: a ReferenceError.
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
                    "SpeakerRef_N_ext_says_String(",
                    "SpeakerRef_N_ext_says_Fn0(",
                    "Step_N_ext_sound_String(",
                    "Step_N_ext_sound_Int(",
                    "PlayerVoice2_N_ext_chooses_String(",
                    "PlayerVoice2_N_ext_chooses_Fn0(",
                    "Row_N_ext_signals_String(",
                    "Row_N_ext_signals_Int(",
                    "String_N_ext_goesTo(",
                    "Choice_N_ext_showWhen(",
                    "Choice_N_ext_completes(",
                ),
        )
    }

    /**
     * A classpath PROPERTY the frontend bound reads the way the library emitted it: an ACCESSOR
     * call for a getter-backed member of a class and of an object — dotted, through a chain and
     * through a safe call — and a FIELD for a plain one. The by-name classpath route found no
     * `@NativeName` and read every one as a field: undefined.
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
            emitted = listOf(".getSpeaker()", ".getIsResolved()", ".getLabel()", ".getId()", ".getGreetPrompt()", "QuestKit2.getQuests()", "QuestKit2.stamp", "scope.counter"),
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
            emitted = listOf("Consumer.__ktox_interfaces = [\"Hook\"]"),
        )
    }

    /**
     * The invoke faces on the classpath: an EXTENSION `operator fun invoke` from the jar called
     * through a local is the extension's scoped free face, and a consumer's override of a library
     * interface's `operator fun invoke`, written without repeating the keyword, is the class's
     * `invoke` — for the local's bare call, the interface-typed call and the library's own `h(7)`.
     */
    @Test
    fun `the invoke faces on the classpath ride the extension's free face and the override's invoke`() {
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
            emitted = listOf("Voice2_N_ext_invoke(v, 5)"),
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
            emitted = listOf("SpeakerRef_N_ext_says_String(", ".getSpeaker()", "Step_N_ext_sound_String("),
        )
    }

    /**
     * A classpath library ktox emitted NOTHING for - its archive carries no symbol index - TYPES a
     * foreign object, and every face of it is read as one: its getter-backed property is a FIELD,
     * its var is assigned as a field, and the interface it declares is nobody's recorded
     * membership. This is the panorama layout DSL's `Panel` over the engine's own panel: reading
     * it the way an EMITTED class is read calls `getActualuiscale_x()` on an object that has only
     * fields, and answers undefined. The object here is written by hand, as the engine's is.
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
        assertRuns(
            listOf("var nativePanel = { computed: \"reads\", slot: 0 };", consumer),
            "reads:3:true",
            consumer,
        )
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
