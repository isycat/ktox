package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * JS parity for the IR rare-shape lowerings (the lua suite pins these in LoweringRareShapeTest /
 * SafeWriteStatementTest): the accessor-compound matrix, safe writes, and value-position inc/dec are
 * lowered ONCE in core — this pins how the JS emitter renders the lowered trees.
 */
class JsIrShapeParityTest {
    private fun transpile(source: String): String {
        val tempDir = Files.createTempDirectory("ktox-js-ir-parity-test").toFile()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source) }
            return KotlinToJsTranspiler(useV8 = true)
                .use { it.transpile(file, allSourceFiles = listOf(file)) }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private val holder =
        """
        class Holder {
            @get:NativeName("GetHp")
            @set:NativeName("SetHp")
            var hp: Int = 0

            @get:NativeName("GetMana")
            @NativeName("mana_field")
            var mixedA: Int = 0

            @set:NativeName("SetGold")
            @NativeName("gold_field")
            var mixedB: Int = 0
        }
        """.trimIndent()

    @Test
    fun `accessor compound matrix renders call and field sides correctly`() {
        val js =
            transpile(
                holder + "\n" +
                    """
                    fun exercise(h: Holder) {
                        h.hp += 5
                        h.mixedA += 3
                        h.mixedB += 2
                    }
                    """.trimIndent(),
            )
        assertTrue(js.contains("h.SetHp(((h.GetHp() + 5) | 0));"), "call+call compound:\n$js")
        assertTrue(js.contains("h.mana_field = ((h.GetMana() + 3) | 0);"), "call-getter + field-setter:\n$js")
        assertTrue(js.contains("h.SetGold(((h.gold_field + 2) | 0));"), "field-getter + call-setter:\n$js")
    }

    @Test
    fun `safe writes render through optional chaining or a guard`() {
        val js =
            transpile(
                holder + "\n" +
                    """
                    fun poke(hn: Holder?) {
                        hn?.hp = 5
                        hn?.hp += 7
                    }
                    """.trimIndent(),
            )
        assertTrue(js.contains("SetHp(5)"), "safe accessor write must call the setter:\n$js")
        assertTrue(js.contains("SetHp") && js.contains("GetHp() + 7"), "safe compound must pair the accessors:\n$js")
        assertFalse(js.contains("hn.hp ="), "the source property must never be written as a field:\n$js")
    }

    @Test
    fun `value-position inc-dec yields old and new values`() {
        val js =
            transpile(
                holder + "\n" +
                    """
                    fun bump(h: Holder): Int {
                        val old = h.hp++
                        val fresh = ++h.hp
                        return old + fresh
                    }
                    """.trimIndent(),
            )
        assertTrue(js.contains("__ktox_old"), "postfix must capture the OLD value:\n$js")
        assertTrue(js.contains("__ktox_new"), "prefix must capture the NEW value:\n$js")
        assertTrue(js.contains("h.SetHp(((__ktox_old + 1) | 0));"), "postfix writes old+1:\n$js")
        assertTrue(js.contains("SetHp(__ktox_new)"), "prefix writes the new value:\n$js")
    }

    @Test
    fun `coerceIn bounds with internal commas stay intact`() {
        // A bound containing a call with its own commas (`full.coerceAtMost(9)` emits Math.min(full, 9)) must
        // never be comma-SPLIT into fragments (this emitted unparseable JS). The bound was a Double's .toInt(),
        // parseInt(x, 10), until the conversions were told apart: that one is ktox_toInt32(x) now, without a comma.
        val js =
            transpile(
                """
                fun clampDeg(fraction: Double, full: Int): Int = (fraction * full).toInt().coerceIn(1, full.coerceAtMost(9))
                """.trimIndent(),
            )
        assertTrue(js.contains("Math.min(full, 9))"), "the upper bound keeps its full expression:\n$js")
        assertFalse(js.contains("Math.min(full);"), "no truncated fragment:\n$js")
    }

    @Test
    fun `complex receivers of compounds evaluate once via the hoisted local`() {
        val js =
            transpile(
                holder + "\n" +
                    """
                    object Registry {
                        @NativeName("Find")
                        fun find(): Holder = Holder()
                    }

                    fun exercise() {
                        Registry.find().hp += 5
                    }
                    """.trimIndent(),
            )
        assertTrue(js.contains("__ktox_recv"), "complex receiver must hoist:\n$js")
        assertTrue(js.split("Registry.Find()").size - 1 == 1, "receiver evaluates ONCE:\n$js")
    }
}
