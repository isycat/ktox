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
                    changedNames = KtoxDeclarationShapes.changedNames(beforeShapes, afterShapes),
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
    fun `a changed default value reaches its callers`() {
        val module =
            mapOf(
                "Item.kt" to "@JvmInline\nvalue class Item(val value: String = \"a\")\n",
                "Use.kt" to "fun fresh() = Item()\n",
            )
        assertEquals(setOf("Use.kt"), affected(module, "Item.kt" to "@JvmInline\nvalue class Item(val value: String = \"b\")\n"))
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
}
