package com.isycat.ktox.core

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The incremental guard: what counts as a DECLARATION-SHAPE change, and what does not.
 *
 * The case that earned it is the first one here. `val actives` gained a custom getter, so every
 * call site in every other file had to stop emitting a field read and start emitting a getter
 * call — and those files had not changed, so an incremental run left them behind, reading a
 * field that no longer existed. Green build, nil at runtime.
 */
class KtoxApiSignatureTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val parser by lazy { KotlinParser(emptySet()) }

    private fun signature(vararg sources: Pair<String, String>): String {
        val parsed =
            sources.associate { (name, text) ->
                val file = File(temp.newFolder(), name).apply { parentFile.mkdirs(); writeText(text.trimIndent()) }
                file to parser.parseFile(file)
            }
        return KtoxApiSignature.of(parsed)
    }

    /** A property gaining an accessor changes how EVERY reader of it must be emitted. */
    @Test
    fun `a val gaining a custom getter is a shape change`() {
        val before =
            signature(
                "Bus.kt" to """
                class Bus {
                    var actives: List<String> = emptyList()
                }
                """,
            )
        val after =
            signature(
                "Bus.kt" to """
                class Bus {
                    private var standing: List<String> = emptyList()
                    val actives: List<String> get() = standing
                }
                """,
            )
        assertNotEquals(before, after, "a field becoming a getter must re-emit the module")
    }

    /** The case the incremental path exists for: a body edit is not a shape change. */
    @Test
    fun `rewriting a function body is not a shape change`() {
        val before =
            signature(
                "Math.kt" to """
                object Math {
                    fun total(values: List<Int>): Int {
                        var sum = 0
                        for (v in values) sum += v
                        return sum
                    }
                }
                """,
            )
        val after =
            signature(
                "Math.kt" to """
                object Math {
                    fun total(values: List<Int>): Int {
                        return values.sum()
                    }
                }
                """,
            )
        assertEquals(before, after, "a body rewrite must stay on the incremental path")
    }

    /** A PRIVATE member counts: one named after a stdlib function captures its lowering
     * module-wide, which is a fact about files that cannot even see the declaration. */
    @Test
    fun `a private member is part of the shape`() {
        val before =
            signature(
                "Holder.kt" to """
                class Holder {
                    private fun size(): Int = 0
                }
                """,
            )
        val after =
            signature(
                "Holder.kt" to """
                class Holder {
                    private fun isEmpty(): Boolean = true
                }
                """,
            )
        assertNotEquals(before, after, "a private member can capture a lowering module-wide")
    }

    /** Signature/param changes and import changes both steer resolution elsewhere. */
    @Test
    fun `a changed signature or import list is a shape change`() {
        val base = "Api.kt" to """
            import kotlin.math.max

            fun pick(a: Int, b: Int): Int = max(a, b)
            """
        val reordered = "Api.kt" to """
            import kotlin.math.max

            fun pick(b: Int, a: Int): Int = max(a, b)
            """
        val reimported = "Api.kt" to """
            import kotlin.math.min

            fun pick(a: Int, b: Int): Int = min(a, b)
            """
        assertNotEquals(signature(base), signature(reordered), "parameter names and order are shape")
        assertNotEquals(signature(base), signature(reimported), "imports steer resolution")
    }

    /** The stored-signature protocol: nothing recorded means "re-emit", and only a full
     * emission may record — a run that threw must not convince the next one it is current. */
    @Test
    fun `the recorded signature drives the decision and survives a round trip`() {
        val scratch = temp.newFolder()
        val sig = signature("A.kt" to "fun a(): Int = 1")
        assertTrue(KtoxApiSignature.changedSince(scratch, sig), "nothing recorded yet means re-emit")
        KtoxApiSignature.write(scratch, sig)
        assertFalse(KtoxApiSignature.changedSince(scratch, sig), "the recorded shape is current")
        assertTrue(
            KtoxApiSignature.changedSince(scratch, signature("A.kt" to "fun a(): String = \"1\"")),
            "a different shape against the same record must re-emit",
        )
    }

    /** No declared type: other files see the INFERRED one, so the text it is inferred from is shape. */
    @Test
    fun `an inferred type's source is a shape change, a declared type's body is not`() {
        fun one(body: String) = signature("Config.kt" to body)
        assertNotEquals(one("val limit = 3\n"), one("val limit = \"three\"\n"), "inferred from the initializer")
        assertNotEquals(one("fun limit() = 3\n"), one("fun limit() = \"three\"\n"), "inferred from the expression body")
        assertNotEquals(one("val limit by lazy { 3 }\n"), one("val limit by lazy { \"three\" }\n"), "inferred from the delegate")
        assertNotEquals(
            one("val limit get() = 3\n"),
            one("val limit get() = \"three\"\n"),
            "inferred from the getter's expression body",
        )
        assertEquals(one("val limit: Int = 3\n"), one("val limit: Int = 4\n"), "a declared type hides its initializer")
        assertEquals(one("fun limit(): Int = 3\n"), one("fun limit(): Int = 4\n"), "a declared type hides its body")
    }

    /** Call sites in OTHER files emit a default's expression (`Item()` on a value class IS its default). */
    @Test
    fun `a changed default value is a shape change`() {
        assertNotEquals(
            signature("Item.kt" to "@JvmInline\nvalue class Item(val value: String = \"a\")\n"),
            signature("Item.kt" to "@JvmInline\nvalue class Item(val value: String = \"b\")\n"),
        )
        assertNotEquals(
            signature("Spawn.kt" to "fun spawn(count: Int = 1) {}\n"),
            signature("Spawn.kt" to "fun spawn(count: Int = 2) {}\n"),
        )
    }

    @Test
    fun `class kind, type parameters and bounds are shape`() {
        assertNotEquals(signature("Unit.kt" to "class Unit\n"), signature("Unit.kt" to "interface Unit\n"))
        assertNotEquals(signature("Unit.kt" to "class Unit\n"), signature("Unit.kt" to "object Unit\n"))
        assertNotEquals(
            signature("Pick.kt" to "fun <T> pick(a: T): T = a\n"),
            signature("Pick.kt" to "fun <T : CharSequence> pick(a: T): T = a\n"),
        )
        assertNotEquals(signature("Box.kt" to "class Box<T>(val v: T)\n"), signature("Box.kt" to "class Box<out T>(val v: T)\n"))
    }
}
