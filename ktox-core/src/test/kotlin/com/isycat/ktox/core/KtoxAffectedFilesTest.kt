package com.isycat.ktox.core

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals

/**
 * Which unchanged files a declaration change reaches. Every case is a whole miniature module edited
 * once: `before` and `after` differ in exactly one file, and the assertion is the set of OTHER files
 * whose emission the edit can change.
 */
class KtoxAffectedFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun affected(
        before: Map<String, String>,
        edit: Pair<String, String?>,
    ): Set<String> {
        val dir = temp.newFolder()
        val parserBefore = KotlinParser(emptySet())
        val parserAfter = KotlinParser(emptySet())
        try {
            fun parse(
                parser: KotlinParser,
                sources: Map<String, String>,
            ): Map<File, org.jetbrains.kotlin.psi.KtFile> =
                sources.entries.associate { (name, text) ->
                    val file = File(dir, name)
                    file.writeText(text.trimIndent())
                    file to parser.parseFile(file)
                }
            val beforeFiles = parse(parserBefore, before)
            val beforeShapes = KtoxDeclarationShapes.of(beforeFiles) { f, _ -> f.name }
            val after = before.toMutableMap()
            if (edit.second == null) {
                after.remove(edit.first)
                File(dir, edit.first).delete()
            } else {
                after[edit.first] = edit.second!!
            }
            val afterFiles = parse(parserAfter, after)
            val afterShapes = KtoxDeclarationShapes.of(afterFiles) { f, _ -> f.name }
            val result =
                KtoxAffectedFiles.compute(
                    changes = KtoxDeclarationShapes.changes(beforeShapes, afterShapes),
                    files = afterFiles,
                    shapes = afterFiles.keys.associateWith { afterShapes.files.getValue(it.name) },
                )
            return result.affected.map { it.name }.toSet() - edit.first
        } finally {
            parserBefore.close()
            parserAfter.close()
        }
    }

    @Test
    fun `a body edit reaches nothing`() {
        val module =
            mapOf(
                "A.kt" to "fun heal(amount: Int): Int {\n    return amount + 1\n}\n",
                "B.kt" to "fun use(): Int = heal(2)\n",
            )
        assertEquals(emptySet(), affected(module, "A.kt" to "fun heal(amount: Int): Int {\n    return amount + 2\n}\n"))
    }

    @Test
    fun `a new unused declaration reaches nothing`() {
        val module = mapOf("A.kt" to "fun heal(): Int = 1\n", "B.kt" to "fun use(): Int = heal()\n")
        assertEquals(emptySet(), affected(module, "A.kt" to "fun heal(): Int = 1\n\nfun probe(): Int = 2\n"))
    }

    @Test
    fun `a field becoming a getter reaches its readers and nobody else`() {
        val module =
            mapOf(
                "Bus.kt" to "class Bus {\n    val actives: Int = 3\n}\n",
                "Reader.kt" to "fun read(b: Bus): Int = b.actives\n",
                "Other.kt" to "fun other(b: Bus): Bus = b\n",
            )
        assertEquals(
            setOf("Reader.kt"),
            affected(module, "Bus.kt" to "class Bus {\n    val actives: Int get() = 3\n}\n"),
        )
    }

    /** The reader never spells `Pocket`: the change flows to it through `party`'s declared type. */
    @Test
    fun `a reshaped class reaches files through declarations whose types name it`() {
        val module =
            mapOf(
                "Pocket.kt" to "class Pocket {\n    val hp: Int = 1\n}\n",
                "Party.kt" to "fun party(): List<Pocket> = listOf(Pocket())\n",
                "Reader.kt" to "fun lead() = party().first()\n",
                "Stranger.kt" to "fun stranger(): Int = 7\n",
            )
        assertEquals(
            setOf("Party.kt", "Reader.kt"),
            affected(module, "Pocket.kt" to "interface Pocket {\n    val hp: Int\n}\n"),
        )
    }

    /** `a + b` looks up `plus` without spelling it. */
    @Test
    fun `an operator change reaches files using the operator's syntax`() {
        val module =
            mapOf(
                "Vec.kt" to "class Vec(val x: Int)\n\noperator fun Vec.plus(o: Vec): Vec = Vec(x + o.x)\n",
                "Use.kt" to "fun sum(a: Vec, b: Vec) = a + b\n",
                "Index.kt" to "fun first(xs: List<Int>): Int = xs[0]\n",
            )
        assertEquals(
            setOf("Use.kt"),
            affected(module, "Vec.kt" to "class Vec(val x: Int)\n\noperator fun Vec.plus(o: Vec): Int = x + o.x\n"),
        )
    }

    /** No declared type: `mid`'s type is `base`'s, so `top` sees `base` change through `mid`. */
    @Test
    fun `an inferred type chain carries a change through every link`() {
        val module =
            mapOf(
                "Base.kt" to "fun base() = 1\n",
                "Mid.kt" to "fun mid() = base()\n",
                "Top.kt" to "fun top() = mid()\n",
                "Typed.kt" to "fun typed(): Int = 3\n",
            )
        assertEquals(setOf("Mid.kt", "Top.kt"), affected(module, "Base.kt" to "fun base() = \"one\"\n"))
    }

    @Test
    fun `a changed default value reaches a construction that omits it`() {
        val module =
            mapOf(
                "Item.kt" to "@JvmInline\nvalue class Item(val value: String = \"a\")\n",
                "Use.kt" to "fun fresh() = Item()\n",
            )
        assertEquals(setOf("Use.kt"), affected(module, "Item.kt" to "@JvmInline\nvalue class Item(val value: String = \"b\")\n"))
    }

    /** Only a use that leaves the argument out can emit the default's text. */
    @Test
    fun `a changed default value does not reach uses that pass the argument or only name the type`() {
        val module =
            mapOf(
                "Card.kt" to "class Card(val cost: Int = 3, val name: String = \"a\")\n",
                "Positional.kt" to "fun positional() = Card(5, \"b\")\n",
                "Named.kt" to "fun named() = Card(name = \"b\", cost = 1)\n",
                "Typed.kt" to "fun typed(card: Card): Int = card.cost\n",
                "Omits.kt" to "fun omits() = Card(name = \"b\")\n",
            )
        assertEquals(
            setOf("Omits.kt"),
            affected(module, "Card.kt" to "class Card(val cost: Int = 4, val name: String = \"a\")\n"),
        )
    }

    @Test
    fun `a changed default value reaches a subclass whose supertype call omits it`() {
        val module =
            mapOf(
                "Base.kt" to "open class Base(val hp: Int = 10)\n",
                "Sub.kt" to "class Sub : Base()\n",
                "Passing.kt" to "class Passing : Base(3)\n",
            )
        assertEquals(setOf("Sub.kt"), affected(module, "Base.kt" to "open class Base(val hp: Int = 20)\n"))
    }

    /** A reference and an aliased import both call the function where no argument list is visible. */
    @Test
    fun `a changed default value reaches callable references and aliased imports`() {
        val module =
            mapOf(
                "Make.kt" to "package p\n\nfun make(size: Int = 1): Int = size\n",
                "Ref.kt" to "package p\n\nval maker = ::make\n",
                "Alias.kt" to "import p.make as build\n\nfun built() = build()\n",
                "Passing.kt" to "package p\n\nfun passing() = make(2)\n",
            )
        assertEquals(
            setOf("Ref.kt", "Alias.kt"),
            affected(module, "Make.kt" to "package p\n\nfun make(size: Int = 2): Int = size\n"),
        )
    }

    /** A trailing lambda fills the LAST parameter, never a positional slot before it. */
    @Test
    fun `a trailing lambda supplies only the last parameter`() {
        val module =
            mapOf(
                "Loop.kt" to "fun loop(times: Int = 1, block: () -> Unit = {}) {\n    repeat(times) { block() }\n}\n",
                "Passes.kt" to "fun passes() = loop(2) { }\n",
                "Omits.kt" to "fun omits() = loop { }\n",
            )
        assertEquals(
            setOf("Omits.kt"),
            affected(module, "Loop.kt" to "fun loop(times: Int = 3, block: () -> Unit = {}) {\n    repeat(times) { block() }\n}\n"),
        )
    }

    /** `Deck()` omits Card's argument under a name no use of Card spells. */
    @Test
    fun `a typealiased declaration's default change counts in full`() {
        val module =
            mapOf(
                "Card.kt" to "class Card(val cost: Int = 3)\n",
                "Alias.kt" to "typealias Deck = Card\n",
                "Use.kt" to "fun use() = Deck()\n",
                "Stranger.kt" to "fun stranger(): Int = 1\n",
            )
        assertEquals(setOf("Alias.kt", "Use.kt"), affected(module, "Card.kt" to "class Card(val cost: Int = 4)\n"))
    }

    @Test
    fun `a deleted file reaches everything that mentioned its declarations`() {
        val module =
            mapOf(
                "Gone.kt" to "fun gone(): Int = 1\n",
                "Use.kt" to "fun use(): Int = gone()\n",
                "Other.kt" to "fun other(): Int = 2\n",
            )
        assertEquals(setOf("Use.kt"), affected(module, "Gone.kt" to null))
    }

    /** A new subtype changes the set a `when` over the sealed parent covers. */
    @Test
    fun `a new subtype reaches files mentioning its supertype`() {
        val module =
            mapOf(
                "Shape.kt" to "sealed interface Shape\n\nclass Round : Shape\n",
                "Draw.kt" to "fun draw(s: Shape): Int = when (s) {\n    is Round -> 1\n}\n",
            )
        assertEquals(
            setOf("Draw.kt"),
            affected(module, "Shape.kt" to "sealed interface Shape\n\nclass Round : Shape\n\nclass Square : Shape\n"),
        )
    }

    /** A KV spec's annotation arguments: its supertype's subtype set is the same, so its siblings are untouched. */
    @Test
    fun `an annotation argument change on a subtype reaches only the files naming it`() {
        val module =
            mapOf(
                "Base.kt" to "interface Ability\n",
                "Refresh.kt" to "@Spec(cooldown = 1)\nclass Refresh : Ability\n",
                "Other.kt" to "class Other : Ability\n",
                "Registry.kt" to "fun all(): List<Any> = listOf(Refresh())\n",
            )
        assertEquals(setOf("Registry.kt"), affected(module, "Refresh.kt" to "@Spec(cooldown = 2)\nclass Refresh : Ability\n"))
    }

    @Test
    fun `a changed supertype list reaches files mentioning either supertype`() {
        val module =
            mapOf(
                "Shape.kt" to "sealed interface Shape\n\nsealed interface Body\n",
                "Round.kt" to "class Round : Shape\n",
                "DrawShape.kt" to "fun draw(s: Shape): Int = 1\n",
                "DrawBody.kt" to "fun weigh(b: Body): Int = 1\n",
                "Stranger.kt" to "fun stranger(): Int = 1\n",
            )
        assertEquals(setOf("Shape.kt", "DrawShape.kt", "DrawBody.kt"), affected(module, "Round.kt" to "class Round : Body\n"))
    }

    /** `make`'s declared type now names another Token; `count` spells nothing the import brings in. */
    @Test
    fun `a swapped import reaches the users of declarations whose signatures spell it`() {
        val module =
            mapOf(
                "A.kt" to "package a\n\nclass Token\n",
                "B.kt" to "package b\n\nclass Token\n",
                "Make.kt" to "package m\n\nimport a.Token\n\nfun make(): Token = Token()\n\nfun count(): Int = 1\n",
                "UseMake.kt" to "package u\n\nimport m.make\n\nfun useMake() = make()\n",
                "UseCount.kt" to "package u\n\nimport m.count\n\nfun useCount(): Int = count()\n",
            )
        assertEquals(
            setOf("UseMake.kt"),
            affected(module, "Make.kt" to "package m\n\nimport b.Token\n\nfun make(): Token = Token()\n\nfun count(): Int = 1\n"),
        )
    }

    @Test
    fun `an added import no signature spells reaches nothing`() {
        val module =
            mapOf(
                "A.kt" to "package a\n\nclass Token\n",
                "Make.kt" to "package m\n\nfun count(): Int = 1\n",
                "UseCount.kt" to "package u\n\nimport m.count\n\nfun useCount(): Int = count()\n",
            )
        assertEquals(emptySet(), affected(module, "Make.kt" to "package m\n\nimport a.Token\n\nfun count(): Int = 1\n"))
    }

    /** A star import can bring any name into scope. */
    @Test
    fun `a changed star import reaches every name of its file`() {
        val module =
            mapOf(
                "A.kt" to "package a\n\nclass Token\n",
                "Make.kt" to "package m\n\nfun count(): Int = 1\n",
                "UseCount.kt" to "package u\n\nimport m.count\n\nfun useCount(): Int = count()\n",
            )
        assertEquals(setOf("UseCount.kt"), affected(module, "Make.kt" to "package m\n\nimport a.*\n\nfun count(): Int = 1\n"))
    }

    /** Round now extends b's Shape: both Shapes' subtype sets moved. */
    @Test
    fun `a swapped import of a supertype reaches files mentioning that supertype`() {
        val module =
            mapOf(
                "A.kt" to "package a\n\nsealed interface Shape\n",
                "B.kt" to "package b\n\nsealed interface Shape\n",
                "Round.kt" to "package r\n\nimport a.Shape\n\nclass Round : Shape\n",
                "Draw.kt" to "package d\n\nimport a.Shape\nimport r.Round\n\nfun draw(s: Shape): Int = when (s) {\n    is Round -> 1\n}\n",
                "Stranger.kt" to "package s\n\nfun stranger(): Int = 1\n",
            )
        assertEquals(setOf("A.kt", "B.kt", "Draw.kt"), affected(module, "Round.kt" to "package r\n\nimport b.Shape\n\nclass Round : Shape\n"))
    }
}
