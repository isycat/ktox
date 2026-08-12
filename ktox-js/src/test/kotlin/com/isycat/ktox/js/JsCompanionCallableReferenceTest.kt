package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * A callable reference to a companion member, EXECUTED, in every spelling Kotlin allows for it.
 *
 * The runtime half is the point. `TestCatOwooOo.Companion::isCute` has been in
 * [JsNativeNameTest] since the `@NativeName` work and the assertion there is `.every(` — which the
 * broken emission satisfies, because what breaks is the CALLBACK and not the call around it.
 * `Card.Companion::isSet` emitted `(..._args) => Card.Companion.isSet(..._args)`, and `Card.Companion`
 * is not a thing: the companion's members are emitted as `static` on the class. Nothing fails until
 * the callback actually fires, so only running it catches this.
 */
class JsCompanionCallableReferenceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-companion-ref").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** Runs `probe()` under node in strict mode and asserts what it answers. */
    private fun assertProbeAnswers(
        js: String,
        expected: Int,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\n" + js + "\n\n" +
                "const got = probe();\n" +
                "if (got !== $expected) { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "companion-ref.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    private fun cardSource(reference: String): String =
        """
        class Card(val offerId: String) {
            companion object {
                fun isSet(card: Card): Boolean = card.offerId.isNotEmpty()
            }
        }

        fun probe(): Int = listOf(Card(""), Card("a"), Card("b")).filter($reference).size
        """.trimIndent()

    @Test
    fun `an explicitly qualified companion reference calls the static it names`() {
        val js = transpile(cardSource("Card.Companion::isSet"))
        assertFalse(
            js.contains("Card.Companion"),
            "the companion's members are statics on the class; `Card.Companion` is not a runtime object:\n$js",
        )
        assertProbeAnswers(js, 2)
    }

    @Test
    fun `the bare type-qualified spelling of the same member still works`() {
        val js = transpile(cardSource("Card::isSet"))
        assertFalse(js.contains("Card.Companion"), js)
        assertProbeAnswers(js, 2)
    }

    @Test
    fun `an implicit companion reference from inside the class still works`() {
        // The control that matters most: this spelling was never broken, and the fix for the
        // qualified one must not disturb the routing that makes it work.
        val js =
            transpile(
                """
                class Card(val offerId: String) {
                    companion object {
                        fun isSet(card: Card): Boolean = card.offerId.isNotEmpty()

                        fun setOnes(cards: List<Card>): List<Card> = cards.filter(::isSet)
                    }
                }

                fun probe(): Int = Card.setOnes(listOf(Card(""), Card("a"), Card("b"))).size
                """.trimIndent(),
            )
        assertFalse(js.contains("Card.Companion"), js)
        assertProbeAnswers(js, 2)
    }

    @Test
    fun `a companion reference passed to a user-defined higher-order function is called too`() {
        // A stdlib higher-order function is lowered; a user-defined one is not, so the reference
        // reaches the call site as a bare value. Both have to name something callable.
        val js =
            transpile(
                """
                class Card(val offerId: String) {
                    companion object {
                        fun isSet(card: Card): Boolean = card.offerId.isNotEmpty()
                    }
                }

                fun countMatching(cards: List<Card>, predicate: (Card) -> Boolean): Int {
                    var n = 0
                    for (card in cards) if (predicate(card)) n++
                    return n
                }

                fun probe(): Int = countMatching(listOf(Card(""), Card("a"), Card("b")), Card.Companion::isSet)
                """.trimIndent(),
            )
        assertFalse(js.contains("Card.Companion"), js)
        assertProbeAnswers(js, 2)
    }
}
