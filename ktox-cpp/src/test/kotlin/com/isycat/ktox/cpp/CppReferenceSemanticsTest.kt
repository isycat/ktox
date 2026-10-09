package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * EXECUTED contract for the reference model: Kotlin objects are REFERENCES, and the emitted
 * C++ (std::shared_ptr values) must answer exactly what Kotlin answers. Every pin here is a
 * shape the old value model got WRONG with exit 0 — mutation through a parameter landing on a
 * copy, polymorphic dispatch slicing to the base — or a semantic the reference model itself
 * introduces and must keep Kotlin-true (identity vs structural equality, null-safe calls,
 * reference casts).
 */
@RunWith(CppProbeBatch::class)
class CppReferenceSemanticsTest {
    // ── The two proven defects ────────────────────────────────────────────────

    @Test
    fun `mutation through a parameter is visible to the caller`() {
        CppExecutionHarness.assertProbe(
            """
            class Box(var n: Int)
            fun bump(b: Box) { b.n = b.n + 1 }
            fun probe(): Int {
                val b = Box(0)
                bump(b)
                bump(b)
                return b.n
            }
            """,
            "2",
        )
    }

    @Test
    fun `a derived instance never slices - dispatch through parameter and base-typed val`() {
        CppExecutionHarness.assertProbe(
            """
            open class Animal {
                open fun sound(): String = "..."
            }
            class Dog : Animal() {
                override fun sound(): String = "Woof"
            }
            fun heard(a: Animal): String = a.sound()
            fun probe(): String {
                val a: Animal = Dog()
                return heard(Dog()) + "/" + a.sound()
            }
            """,
            "Woof/Woof",
        )
    }

    // ── Identity and equality ────────────────────────────────────────────────

    @Test
    fun `identity is reference identity and default equality is identity`() {
        CppExecutionHarness.assertProbe(
            """
            class Tag(val n: Int)
            fun probe(): String {
                val a = Tag(1)
                val b = a
                val c = Tag(1)
                return "${'$'}{a === b},${'$'}{a === c},${'$'}{a == c},${'$'}{a == b}"
            }
            """,
            "true,false,false,true",
        )
    }

    @Test
    fun `an equals overload leaves == as reference identity`() {
        // Kotlin's `==` calls `equals(other: Any?)`, the override every class inherits. A member
        // `fun equals(other: Word)` is an overload that only an explicit `a.equals(b)` reaches, so
        // `==` stays identity here; this test used to pin `true` for `a == b`, which Kotlin never answers.
        CppExecutionHarness.assertProbe(
            """
            class Word(val s: String) {
                fun equals(other: Word): Boolean = other.s == s
            }
            fun probe(): String {
                val a = Word("hi")
                val b = Word("hi")
                val c = Word("no")
                return "${'$'}{a == b},${'$'}{a == c},${'$'}{a === b},${'$'}{a.equals(b)}"
            }
            """,
            "false,false,false,true",
        )
    }

    // ── Mutation reaches through every container and receiver shape ──────────

    @Test
    fun `mutation through a list element is visible through the list`() {
        CppExecutionHarness.assertProbe(
            """
            class Box(var n: Int)
            fun probe(): Int {
                val boxes = listOf(Box(1), Box(2))
                boxes[0].n = 40
                val first = boxes[0]
                first.n = first.n + 2
                return first.n + boxes[1].n
            }
            """,
            "44",
        )
    }

    @Test
    fun `mutation through an extension receiver is visible to the caller`() {
        CppExecutionHarness.assertProbe(
            """
            class Box(var n: Int)
            fun Box.bump() {
                n = n + 1
            }
            fun probe(): Int {
                val b = Box(0)
                b.bump()
                b.bump()
                return b.n
            }
            """,
            "2",
        )
    }

    @Test
    fun `this escaping as a value keeps identity and dispatch`() {
        CppExecutionHarness.assertProbe(
            """
            open class Node(var hits: Int) {
                fun me(): Node = this
                open fun kind(): String = "node"
            }
            class Leaf : Node(0) {
                override fun kind(): String = "leaf"
            }
            fun probe(): String {
                val leaf = Leaf()
                val viaThis = leaf.me()
                viaThis.hits = 7
                return "${'$'}{leaf.hits},${'$'}{viaThis.kind()},${'$'}{viaThis === leaf}"
            }
            """,
            "7,leaf,true",
        )
    }

    // ── Nullable references ride the existing optional machinery ────────────

    @Test
    fun `nullable reference safe-call and elvis answer kotlin's values`() {
        CppExecutionHarness.assertProbe(
            """
            class Dog(val name: String) {
                fun bark(): String = name + "!"
            }
            fun pick(real: Boolean): Dog? = if (real) Dog("Rex") else null
            fun probe(): String {
                val some = pick(true)
                val none = pick(false)
                val a = some?.bark() ?: "quiet"
                val b = none?.bark() ?: "quiet"
                val c = none?.name ?: "-"
                return "${'$'}a,${'$'}b,${'$'}c,${'$'}{none == null},${'$'}{some != null}"
            }
            """,
            "Rex!,quiet,-,true,true",
        )
    }

    // ── Reference casts and type tests ───────────────────────────────────────

    @Test
    fun `is and safe cast answer kotlin's instance checks on references`() {
        CppExecutionHarness.assertProbe(
            """
            open class Animal {
                open fun sound(): String = "..."
            }
            class Dog : Animal() {
                override fun sound(): String = "Woof"
                fun fetch(): String = "ball"
            }
            class Cat : Animal() {
                override fun sound(): String = "Meow"
            }
            fun probe(): String {
                val a: Animal = Dog()
                val c: Animal = Cat()
                val fetched = (a as Dog).fetch()
                val miss = c as? Dog
                return "${'$'}{a is Dog},${'$'}{c is Dog},${'$'}{c !is Dog},${'$'}fetched,${'$'}{miss == null}"
            }
            """,
            "true,false,true,ball,true",
        )
    }

    @Test
    fun `toString overrides dispatch through base-typed references in templates`() {
        CppExecutionHarness.assertProbe(
            """
            open class Animal {
                open fun sound(): String = "..."
            }
            class Dog : Animal() {
                override fun toString(): String = "Dog(${'$'}{sound()})"
                override fun sound(): String = "Woof"
            }
            fun probe(): String {
                val a: Animal = Dog()
                return "${'$'}a"
            }
            """,
            "Dog(Woof)",
        )
    }

    @Test
    fun `interface-typed references dispatch the implementing override`() {
        CppExecutionHarness.assertProbe(
            """
            interface Speaker {
                fun speak(): String
            }
            class Loud : Speaker {
                override fun speak(): String = "LOUD"
            }
            class Soft : Speaker {
                override fun speak(): String = "soft"
            }
            fun announce(s: Speaker): String = s.speak()
            fun probe(): String = announce(Loud()) + "/" + announce(Soft())
            """,
            "LOUD/soft",
        )
    }

    @Test
    fun `val holds the reference constant while the object stays mutable`() {
        CppExecutionHarness.assertProbe(
            """
            class Counter(var count: Int) {
                fun tick() {
                    count = count + 1
                }
            }
            fun probe(): Int {
                val c = Counter(0)
                c.tick()
                c.tick()
                c.tick()
                return c.count
            }
            """,
            "3",
        )
    }
}
