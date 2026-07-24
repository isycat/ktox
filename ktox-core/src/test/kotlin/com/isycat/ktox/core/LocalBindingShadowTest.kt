package com.isycat.ktox.core
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `isLocalVariableName` is the LOWERING pass's shadow guard — `rewriteBareAccessorRead` trusts it
 * before qualifying a bare name into `this.<name>` when the owner inherits a matching classpath
 * getter. Every local binding form must count (pocket2 KTOX-ISSUES #123: the guard missed
 * FOR-LOOP parameters, so `for (id in 0 until 12)` inside a view object extending Panel — whose
 * compiled `id` getter matched — rewrote the LOCAL to `this.id` and every iteration read the
 * panel's ID STRING; `Players.IsValidPlayerID(this.id)` threw on layout load, killing the
 * scoreboard). Kept in lockstep with the emission-side walk `isShadowedByLocalBinding`.
 */
class LocalBindingShadowTest {
    private lateinit var parser: KotlinParser

    @Before
    fun setUp() {
        parser = KotlinParser()
    }

    @After
    fun tearDown() {
        parser.close()
    }

    /** The reference named [name] inside [body], asserted through `isLocalVariableName`. */
    private fun refInClassMethod(
        body: String,
        name: String,
    ): KtNameReferenceExpression {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class Owner {
                    fun m() {
                        $body
                    }
                    fun sink(x: Any?) {}
                }
                """.trimIndent(),
            )
        return file
            .collectDescendantsOfType<KtNameReferenceExpression>()
            .last { it.getReferencedName() == name && it.parent?.text?.startsWith("sink") != true }
    }

    @Test
    fun `for-loop parameter is a local binding`() {
        val ref = refInClassMethod("for (id in 0 until 12) { sink(id) }", "id")
        assertTrue(ref.isLocalVariableName("id"))
    }

    @Test
    fun `destructured for-loop parameter is a local binding`() {
        val ref = refInClassMethod("for ((id, v) in entries()) { sink(id) }", "id")
        assertTrue(ref.isLocalVariableName("id"))
    }

    @Test
    fun `catch parameter is a local binding`() {
        val ref = refInClassMethod("try { sink(1) } catch (id: Throwable) { sink(id) }", "id")
        assertTrue(ref.isLocalVariableName("id"))
    }

    @Test
    fun `destructuring declaration is a local binding`() {
        val ref = refInClassMethod("val (id, v) = pair(); sink(id)", "id")
        assertTrue(ref.isLocalVariableName("id"))
    }

    @Test
    fun `local val is a local binding`() {
        val ref = refInClassMethod("val id = 7; sink(id)", "id")
        assertTrue(ref.isLocalVariableName("id"))
    }

    @Test
    fun `unbound bare name is NOT a local binding`() {
        val ref = refInClassMethod("sink(id)", "id")
        assertFalse(ref.isLocalVariableName("id"))
    }

    @Test
    fun `reference before the loop is NOT bound by the loop variable`() {
        val ref =
            refInClassMethod(
                """
                sink(id)
                for (id in 0 until 3) { sink(0) }
                """.trimIndent(),
                "id",
            )
        assertFalse(ref.isLocalVariableName("id"))
    }
}
