package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * C++ parity for the IR rare-shape lowerings (lua pins these in LoweringRareShapeTest /
 * SafeWriteStatementTest, js in JsIrShapeParityTest): the accessor-compound matrix, safe writes,
 * and value-position inc/dec are lowered ONCE in core — this pins how the C++ emitter renders
 * the lowered trees.
 */
class CppIrShapeParityTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-ir-parity-test").toFile()
    }

    @After fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(src: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(src.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    private val holder =
        """
        import com.isycat.ktox.annotations.NativeName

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
        val cpp =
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
        assertTrue(cpp.contains("h->SetHp(ktox::add32(h->GetHp(), 5));"), "call+call compound:\n$cpp")
        assertTrue(cpp.contains("h->mana_field = ktox::add32(h->GetMana(), 3);"), "call-getter + field-setter:\n$cpp")
        assertTrue(cpp.contains("h->SetGold(ktox::add32(h->gold_field, 2));"), "field-getter + call-setter:\n$cpp")
    }

    @Test
    fun `value-position inc-dec yields old and new values`() {
        val cpp =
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
        assertTrue(cpp.contains("__ktox_old"), "postfix must capture the OLD value:\n$cpp")
        assertTrue(cpp.contains("__ktox_new"), "prefix must capture the NEW value:\n$cpp")
        assertTrue(cpp.contains("h->SetHp(ktox::add32(__ktox_old, 1));"), "postfix writes old+1:\n$cpp")
        assertTrue(cpp.contains("SetHp(__ktox_new)"), "prefix writes the new value:\n$cpp")
    }

    @Test
    fun `complex receivers of compounds evaluate once via the hoisted local`() {
        val cpp =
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
        assertTrue(cpp.contains("__ktox_recv"), "complex receiver must hoist:\n$cpp")
        // Count CALLS only — the bodied @NativeName member also (correctly) emits its
        // definition, which must not count as an evaluation.
        val occurrences = cpp.split("= Registry::instance().Find()").size - 1
        assertTrue(occurrences == 1, "receiver evaluates ONCE (found $occurrences):\n$cpp")
    }

    @Test
    fun `field-write assignment as implicit lambda return stays a statement`() {
        // Assignment BINARIES in result position stay statements in every target (`return x = y`
        // is invalid lua) — core makes that call once. Lowered setter CALLS may be return-wrapped;
        // that shape is valid everywhere and lua/js render it the same way.
        val cpp =
            transpile(
                holder + "\n" +
                    """
                    fun poke(h: Holder) {
                        h.let { it.mixedA = 9 }
                    }
                    """.trimIndent(),
            )
        assertFalse(cpp.contains("return it->mana_field"), "assignment binary must not be return-wrapped:\n$cpp")
        assertTrue(cpp.contains("it->mana_field = 9"), "the field write must still emit:\n$cpp")
    }

    @Test
    fun `only a real backing-field user gets a backing slot, and a method named field stays a call`() {
        // This emitter asked "does the accessor use `field`?" with a Regex over the accessor's Kotlin
        // SOURCE, and rendered the answer with a Regex over its own emitted text — so a `"field"`
        // string literal and a call to a METHOD named `field` each bought a backing slot for a
        // property that has none, and the call itself came out as `__computed_field(3)`
        // (pocket2 KTOX-ISSUES #244, #251). Core decides now; C++ only names its own slot.
        val cpp =
            transpile(
                """
                class Box {
                    fun field(n: Int): Int = n * 2

                    val computed: Int
                        get() = field(3)

                    val labelled: String
                        get() = "field"

                    var real: Int = 1
                        get() = field + 1
                }
                """.trimIndent(),
            )
        assertTrue(cpp.contains("int32_t __real_field = 1;"), "the real user keeps its slot, with its initializer:\n$cpp")
        assertFalse(cpp.contains("__computed_field"), "a call to a method named field is not a slot:\n$cpp")
        assertFalse(cpp.contains("__labelled_field"), "a string literal is not a slot:\n$cpp")
        assertTrue(cpp.contains("return field(3);"), "the method call keeps its name:\n$cpp")
        assertTrue(cpp.contains("""return "field";"""), "the string literal survives:\n$cpp")
        assertTrue(cpp.contains("return ktox::add32(__real_field, 1);"), "the backing read renders as the slot:\n$cpp")
    }
}
