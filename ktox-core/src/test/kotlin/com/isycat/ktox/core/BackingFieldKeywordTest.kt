package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `isBackingFieldKeyword` is the ONE definition of "is this identifier Kotlin's `field`", and the
 * reason it has to exist: `field` is a soft keyword, so all three backends used to answer the
 * question with a `Regex("\\bfield\\b")` and rewrite everything that spells it. A `"field"` string
 * literal became a silent backing read, a lambda parameter named `field` became
 * `function(self.count)` and a METHOD named `field` became `self:self.strength(3)` — neither of the
 * last two even parses (pocket2 KTOX-ISSUES #244, #251).
 *
 * The shadow walk is the subtle half: `field` is the INNERMOST binding inside an accessor, so a
 * `val field` declared in the accessor wins and the enclosing function's or class's parameter of that
 * name never does.
 */
class BackingFieldKeywordTest {
    private lateinit var parser: KotlinParser

    @Before
    fun setUp() {
        parser = KotlinParser()
    }

    @After
    fun tearDown() {
        parser.close()
    }

    /** Every reference spelled `field` in [source], in source order. */
    private fun fieldRefs(source: String): List<KtNameReferenceExpression> =
        parser.psiFactory
            .createFile("test.kt", source.trimIndent())
            .collectDescendantsOfType<KtNameReferenceExpression>()
            .filter { it.getReferencedName() == "field" }

    private fun single(source: String): KtNameReferenceExpression = fieldRefs(source).single()

    @Test
    fun `a bare read inside an accessor is the keyword`() {
        assertTrue(
            single(
                """
                class Box {
                    var quantity: Int = 1
                        get() = field + 1
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `an assignment target inside an accessor is the keyword`() {
        assertTrue(
            single(
                """
                class Box {
                    var quantity: Int = 1
                        set(value) { field = value }
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `a string literal spelling field is no reference at all`() {
        assertTrue(
            fieldRefs(
                """
                class Box {
                    var label: String = ""
                        get() = "field"
                }
                """,
            ).isEmpty(),
        )
    }

    @Test
    fun `the CALLEE of a method named field is not the keyword`() {
        assertFalse(
            single(
                """
                class Weather {
                    fun field(layer: Int): Int = layer * 2

                    var strength: Int = 1
                        get() = field(3)
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `a member of something else named field is not the keyword`() {
        assertFalse(
            single(
                """
                class Box(val other: Other) {
                    var quantity: Int = 1
                        get() = other.field
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `a lambda parameter declared inside the accessor shadows the keyword`() {
        // The parameter itself is a KtParameter, not a reference; its USE is the reference here.
        assertFalse(
            single(
                """
                class Box {
                    var count: Int = 0
                        get() = listOf(1).map { field -> field * 2 }.size
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `a local val declared inside the accessor shadows the keyword`() {
        assertFalse(
            fieldRefs(
                """
                class Box {
                    var count: Int = 0
                        get() {
                            val field = 7
                            return field
                        }
                }
                """,
            ).single { it.parent !is org.jetbrains.kotlin.psi.KtProperty }.isBackingFieldKeyword(),
        )
    }

    @Test
    fun `a constructor parameter OUTSIDE the accessor does not shadow the keyword`() {
        // The walk is bounded at the accessor. Unbounded — as the shared shadow walk is for its other
        // callers — the enclosing class's primary-constructor parameter would suppress a real backing
        // read, and Kotlin's `field` is the innermost binding: a class-level name can never take it.
        assertTrue(
            single(
                """
                class Box(val field: Int) {
                    var count: Int = 0
                        get() = field
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `field outside any accessor is not the keyword`() {
        assertFalse(
            single(
                """
                class Box(val field: Int) {
                    fun read(): Int = field
                }
                """,
            ).isBackingFieldKeyword(),
        )
    }

    @Test
    fun `an accessor is asked as a whole, and answers for the real user only`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class Box {
                    var label: String = ""
                        get() = "field"

                    var quantity: Int = 1
                        get() = field + 1
                }
                """.trimIndent(),
            )
        val accessors =
            file
                .collectDescendantsOfType<org.jetbrains.kotlin.psi.KtPropertyAccessor>()
                .associateBy { it.property.name }
        assertFalse(accessors.getValue("label").usesBackingField())
        assertTrue(accessors.getValue("quantity").usesBackingField())
    }
}
