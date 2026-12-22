package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The `dev` watch session must emit what the full build emits — on its initial build AND on every
 * batch after it. The session runs the build's own pipeline over one persistent parser whose
 * trees are returned to pristine before each batch, so a batch is the build's incremental run;
 * these tests pin that by comparing every output of a long-lived session, after edits, against
 * a fresh session's full build over the same sources.
 */
class LuaWatchSessionParityTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-lua-watch-parity").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun session(
        src: File,
        out: File,
        shared: File? = null,
        scratch: File = File(tempDir, "scratch-${out.name}"),
        state: File = scratch,
    ) = KotlinToLuaWatchSession(
        sourceDirs = listOf(src),
        rootNamespace = "",
        skipRequirePackages = emptySet(),
        outDir = out,
        copyKtoxLib = true,
        resolutionSourceDirs = listOfNotNull(shared),
        scratchDir = scratch,
        stateDir = state,
    )

    /** Every `.lua` under [dir], by relative path. */
    private fun outputs(dir: File): Map<String, String> =
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "lua" }
            .associate { it.relativeTo(dir).invariantSeparatorsPath to it.readText() }

    /** A FRESH session's full build over the same sources — what the build task emits. */
    private fun freshBuild(
        src: File,
        shared: File? = null,
    ): Map<String, String> {
        val out = File(tempDir, "fresh-" + System.nanoTime())
        session(src, out, shared, scratch = File(tempDir, "fresh-scratch-" + System.nanoTime())).use { it.initialBuild() }
        return outputs(out)
    }

    @Test
    fun `the initial build lowers every file with the whole program in view`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Pure.kt").writeText("interface PureUnit\n")
        File(src, "Mend.kt").writeText(
            """
            fun PureUnit.mend(amount: Int): Int = amount + 1

            val PureUnit.tag: String get() = "unit"
            """.trimIndent(),
        )
        File(src, "Use.kt").writeText(
            """
            fun probe(unit: PureUnit): String = unit.tag + ":" + unit.mend(3)
            """.trimIndent(),
        )
        val out = File(tempDir, "out")
        session(src, out).use { it.initialBuild() }

        val mend = File(out, "Mend.lua").readText()
        val use = File(out, "Use.lua").readText()
        val diagnostics = "Mend.lua:\n$mend\nUse.lua:\n$use"
        assertContains(mend, "function PureUnit_mend(self, amount)", message = diagnostics)
        assertFalse(mend.contains("function PureUnit:mend"), diagnostics)
        assertContains(use, "PureUnit_mend(unit, 3)", message = diagnostics)

        val globals = JsePlatform.standardGlobals()
        globals.load(File(out, "ktox-lib.lua").readText(), "ktox-lib.lua").call()
        globals.load("require = function() end; ktox_require = function() end", "stub.lua").call()
        for (name in listOf("Pure", "Mend", "Use")) {
            globals.load(File(out, "$name.lua").readText(), "@$name.lua").call()
        }
        assertEquals("unit:4", globals.get("probe").call(globals.get("PureUnit")).tojstring(), diagnostics)
    }

    /**
     * After `clean`, the build cache restores a transpile task's output tree and its incremental state
     * dir, never its temporary dir. A session handed the state dir finds the recorded shapes current
     * and re-emits nothing, whatever scratch dir it has.
     */
    @Test
    fun `a session continues the task's state from its state dir, whatever its scratch dir`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Model.kt").writeText("class Counter {\n    val actives: Int = 3\n}\n")
        File(src, "Reader.kt").writeText("fun read(c: Counter): Int = c.actives * 2\n")
        val out = File(tempDir, "out")
        val state = File(tempDir, "state")
        val buildScratch = File(tempDir, "scratch-build")
        session(src, out, scratch = buildScratch, state = state).use { it.initialBuild() }
        assertTrue(com.isycat.ktox.core.KtoxDeclarationShapes.fileIn(state).isFile, "the shapes are recorded in the state dir")
        assertFalse(com.isycat.ktox.core.KtoxDeclarationShapes.fileIn(buildScratch).exists(), "and nowhere else")

        session(src, out, scratch = File(tempDir, "scratch-dev"), state = state).use { session ->
            val initial = session.initialBuild()
            assertFalse(initial.reemittedAll, "the recorded shapes are current")
            assertEquals(emptySet(), initial.processed)
        }
        session(src, out, scratch = File(tempDir, "scratch-other"), state = File(tempDir, "state-other")).use { session ->
            assertTrue(session.initialBuild().reemittedAll, "without the state, nothing says the tree is current")
        }
        assertEquals(freshBuild(src), outputs(out))
    }

    /**
     * A local project dependency's SOURCES are the full build's resolution context: parsed beside
     * the module and never emitted. The session took none, so a shared module's value class was
     * a name the frontend could not resolve and its construction emitted a call to a nil global.
     */
    @Test
    fun `resolution sources shape the output and emit nothing`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val shared = File(tempDir, "shared").apply { mkdirs() }
        File(shared, "Slots.kt").writeText(
            """
            @JvmInline
            value class MoveSlot(
                val index: Int,
            )
            """.trimIndent(),
        )
        File(src, "Use.kt").writeText(
            """
            fun bump(slot: MoveSlot): Int = slot.index + 1

            fun probe(): Int = bump(MoveSlot(4))
            """.trimIndent(),
        )
        val out = File(tempDir, "out")
        session(src, out, shared).use { it.initialBuild() }

        val use = File(out, "Use.lua").readText()
        assertFalse(File(out, "Slots.lua").exists(), "a resolution source emits nothing:\n$use")
        assertContains(use, "return ktox_wrap32(slot + 1)", message = "the value class erases to its value:\n$use")
        assertContains(use, "bump(4)", message = "its construction is the value itself:\n$use")
        val globals = JsePlatform.standardGlobals()
        globals.load(File(out, "ktox-lib.lua").readText(), "ktox-lib.lua").call()
        globals.load("require = function() end; ktox_require = function() end", "stub.lua").call()
        globals.load(use, "@Use.lua").call()
        assertEquals(5, globals.get("probe").call().toint(), use)
    }

    /**
     * After the initial build every tree the session emitted is LOWERED in place. A later batch
     * over a caller of a cross-file extension must see the callee's file as a fresh parser would —
     * pristine — or the call binds against a rewritten declaration and emits something the build
     * never would.
     */
    @Test
    fun `a body edit after the initial build emits what a fresh build emits`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Pure.kt").writeText("interface PureUnit\n")
        File(src, "Mend.kt").writeText(
            """
            fun PureUnit.mend(amount: Int): Int = amount + 1

            val PureUnit.tag: String get() = "unit"
            """.trimIndent(),
        )
        val use = File(src, "Use.kt")
        use.writeText("fun probe(unit: PureUnit): String = unit.tag + \":\" + unit.mend(3)\n")
        val out = File(tempDir, "out")
        session(src, out).use { session ->
            session.initialBuild()
            use.writeText("fun probe(unit: PureUnit): String = unit.mend(5).toString() + \"/\" + unit.tag\n")
            val batch = session.onBatch(changed = setOf(use), deleted = emptySet())
            assertEquals(setOf(use), batch.processed, "a body edit re-emits only its file")
            assertFalse(batch.reemittedAll)
            assertEquals(freshBuild(src), outputs(out))
        }
    }

    /**
     * A default value's text crosses files only where a use leaves the argument out: `Item()` on a
     * value class IS its default. A changed default re-emits those uses, and nothing that passes the
     * argument, and the tree still matches a fresh build.
     */
    @Test
    fun `a changed default re-emits only the uses that omit it, matching a fresh build`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val item = File(src, "Item.kt")
        item.writeText(
            """
            @JvmInline
            value class Item(val value: String = "a")
            """.trimIndent(),
        )
        val omits = File(src, "Omits.kt").apply { writeText("""fun fresh(): Item = Item()""") }
        val passes = File(src, "Passes.kt").apply { writeText("""fun named(): Item = Item("x")""") }
        val out = File(tempDir, "out")
        session(src, out).use { session ->
            session.initialBuild()
            item.writeText(
                """
                @JvmInline
                value class Item(val value: String = "b")
                """.trimIndent(),
            )
            val batch = session.onBatch(changed = setOf(item), deleted = emptySet())
            assertTrue(omits in batch.processed, "the use that omits the argument emits its default: ${batch.processed}")
            assertFalse(passes in batch.processed, "a use passing the argument emits nothing of it: ${batch.processed}")
            assertEquals(freshBuild(src), outputs(out))
        }
    }

    /**
     * A declaration SHAPE change in one file changes the correct output of files nobody touched
     * (a property that gains a getter turns every read of it into a call). The build re-emits the
     * whole module then; so must the session.
     */
    @Test
    fun `a shape change re-emits the files it reaches, matching a fresh build`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val model = File(src, "Model.kt")
        model.writeText(
            """
            class Counter {
                val actives: Int = 3
            }
            """.trimIndent(),
        )
        val reader = File(src, "Reader.kt")
        reader.writeText("fun read(c: Counter): Int = c.actives * 2\n")
        val out = File(tempDir, "out")
        session(src, out).use { session ->
            session.initialBuild()
            val before = File(out, "Reader.lua").readText()
            model.writeText(
                """
                class Counter {
                    val actives: Int
                        get() = 3
                }
                """.trimIndent(),
            )
            val batch = session.onBatch(changed = setOf(model), deleted = emptySet())
            assertFalse(batch.reemittedAll, "shapes moved: only what the change reaches re-emits")
            assertEquals(setOf(reader), batch.affected, "the reader mentions the reshaped property")
            assertEquals(setOf(model, reader), batch.processed)
            val after = File(out, "Reader.lua").readText()
            assertTrue(before != after, "the untouched reader's output follows the getter:\n$after")
            assertEquals(freshBuild(src), outputs(out))
        }
    }

    /** The resolution sources' shapes count too: a shared module's edit re-emits its consumers. */
    @Test
    fun `a resolution source change re-emits the consumers, matching a fresh build`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val shared = File(tempDir, "shared").apply { mkdirs() }
        val slots = File(shared, "Slots.kt")
        slots.writeText("@JvmInline\nvalue class MoveSlot(val index: Int)\n")
        File(src, "Use.kt").writeText("fun bump(slot: MoveSlot): Int = slot.index + 1\n\nfun probe(): Int = bump(MoveSlot(4))\n")
        val out = File(tempDir, "out")
        session(src, out, shared).use { session ->
            session.initialBuild()
            assertContains(File(out, "Use.lua").readText(), "bump(4)")
            slots.writeText("class MoveSlot(val index: Int)\n")
            val batch = session.onBatch(changed = setOf(slots), deleted = emptySet())
            assertEquals(setOf(File(src, "Use.kt")), batch.affected, "the consumer mentions the reshaped class")
            assertFalse(File(out, "Slots.lua").exists(), "a resolution source still emits nothing")
            val use = File(out, "Use.lua").readText()
            assertFalse(use.contains("bump(4)"), "a plain class is constructed, not erased:\n$use")
            assertEquals(freshBuild(src, shared), outputs(out))
        }
    }

    @Test
    fun `a deleted source loses its output and leaves the module`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Keep.kt").writeText("fun keep(): Int = 1\n")
        val gone = File(src, "Gone.kt")
        gone.writeText("fun gone(): Int = 2\n")
        val out = File(tempDir, "out")
        session(src, out).use { session ->
            session.initialBuild()
            assertTrue(File(out, "Gone.lua").isFile)
            gone.delete()
            val batch = session.onBatch(changed = emptySet(), deleted = setOf(gone))
            assertFalse(File(out, "Gone.lua").exists(), "the deleted source's output is removed")
            assertContains(batch.deleted, File(out, "Gone.lua"))
            assertFalse(session.parsedFiles().containsKey(gone), "the parser forgot the file")
            assertEquals(freshBuild(src), outputs(out))
        }
    }

    /**
     * A session started over a tree the build task just emitted (its shape signature current in
     * the scratch dir the two share) re-emits nothing: the staged tree IS the task's.
     */
    @Test
    fun `a second session over a current tree re-emits nothing`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "A.kt").writeText("fun a(): Int = 1\n")
        val out = File(tempDir, "out")
        val scratch = File(tempDir, "scratch")
        session(src, out, scratch = scratch).use { it.initialBuild() }
        val stamp = File(out, "A.lua").lastModified()
        Thread.sleep(20)
        val second = session(src, out, scratch = scratch).use { it.initialBuild() }
        assertTrue(second.processed.isEmpty(), "nothing to re-emit: ${second.processed}")
        assertEquals(stamp, File(out, "A.lua").lastModified(), "the current output is left untouched")

        // …unless an expected output is missing: then the tree cannot be trusted.
        File(out, "A.lua").delete()
        val third = session(src, out, scratch = scratch).use { it.initialBuild() }
        assertEquals(setOf(File(src, "A.kt")), third.processed)
        assertTrue(File(out, "A.lua").isFile)
    }

    /**
     * A function of the runtime written in Kotlin is declared in every file that spells its name, and taken out where no
     * call is its. The package's scope lists it either way, and the next file to call the name reads it there.
     */
    @Test
    fun `a file that only spells a runtime function leaves the package's other callers their function`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        // Read first, and with it the package: from here on its scope lists what each file declares.
        File(src, "Odd.kt").writeText("package deck\n\nfun odd(cards: List<Int>): List<Int> = cards.filterTo(ArrayList()) { it % 2 == 1 }\n")
        File(src, "Bag.kt").writeText("package deck\n\nclass Bag {\n    fun associateTo(): Int = 1\n}\n")
        File(src, "Deck.kt").writeText("package deck\n\nfun index(cards: List<Int>): Map<Int, Int> = cards.associateTo(HashMap()) { it to 1 }\n")
        KotlinToLuaTranspiler().use { transpiler ->
            // In this order: the name is taken out of the first file before the second's call is read.
            val files = listOf("Odd.kt", "Bag.kt", "Deck.kt").map { transpiler.parseFile(File(src, it)) to it }
            val lua = transpiler.transpileBatchWithMapping(files, allParsedFiles = files.map { it.first }).associate { it.first to it.second.content }
            assertFalse("Iterable_associateTo" in lua.getValue("Bag.kt"), lua.getValue("Bag.kt"))
            assertContains(lua.getValue("Deck.kt"), "function Iterable_associateTo")
        }
    }

    /**
     * What a file reaches of the runtime is remembered between batches, for the files an edit does not reach. An edit to
     * another file's declaration that moves the call onto the runtime's function, and off it again, is one that does.
     */
    @Test
    fun `an edit that rebinds an untouched file's call to a runtime function emits what a fresh build emits`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val own = "class Bag {\n    fun associateTo(into: HashMap<Int, Int>, pair: (Int) -> Pair<Int, Int>): HashMap<Int, Int> = into\n}\n\nfun pool(): Bag = Bag()\n"
        val listed = "class Bag\n\nfun pool(): List<Int> = listOf(1, 2)\n"
        val pool = File(src, "Pool.kt").apply { writeText(own) }
        val other = File(src, "Other.kt").apply { writeText("fun other(): Int = 1\n") }
        File(src, "Use.kt").writeText("fun use(): Int = pool().associateTo(HashMap()) { it to 1 }.size\n")
        val out = File(tempDir, "out")
        session(src, out).use { session ->
            session.initialBuild()
            val use = File(out, "Use.lua")
            val called = use.readText()
            for ((file, text) in listOf(other to "fun other(): Int = 2\n", pool to listed, other to "fun other(): Int = 3\n", pool to own)) {
                file.writeText(text)
                session.onBatch(changed = setOf(file), deleted = emptySet())
                assertEquals(freshBuild(src), outputs(out), "after ${file.name} became:\n$text")
                if (file == pool) assertEquals(text == own, use.readText() == called, use.readText())
            }
        }
    }
}
