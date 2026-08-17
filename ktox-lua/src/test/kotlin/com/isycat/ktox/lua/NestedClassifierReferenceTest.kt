package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #228: nested scoping is ERASED at emission (a nested class or enum emits as
 * a flat global, as #12 documents), but a QUALIFIED reference emitted as written — so
 * `EffectUtil.StatusVerdict.LANDS` rendered a member chain onto an object with no such member, a
 * nil index that killed a consumer's battle timer on the first scored status. Emission flattens,
 * so references flatten.
 */
class NestedClassifierReferenceTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-nested-classifier-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileAll(vararg sources: Pair<String, String>): List<String> {
        val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return files.map { transpiler.transpile(it, allSourceFiles = files) }
    }

    @Test
    fun `a cross-file reference to an object-nested enum flattens to the emitted global`() {
        val (holder, user) =
            transpileAll(
                "Holder.kt" to
                    """
                    object Holder {
                        enum class Verdict(val wire: String) {
                            YES("y"),
                            NO("n"),
                        }
                    }
                    """,
                "User.kt" to
                    """
                    fun approve(v: Holder.Verdict): Boolean = v == Holder.Verdict.YES

                    fun wireOf(v: Holder.Verdict): String = v.wire
                    """,
            )

        // The declaration emits flat — that half always worked.
        assertContains(holder, "Verdict.YES")
        // The REFERENCE must land on the same flat global, not on a member the object never had.
        // Checked on CODE lines: the LuaLS `---@param` annotations keep the Kotlin-qualified type
        // name, and they are comments.
        val codeLines = user.lines().filterNot { it.trimStart().startsWith("---") }
        assertFalse(
            codeLines.any { it.contains("Holder.Verdict") },
            "the qualifier must flatten:\n$user",
        )
        assertContains(user, "Verdict.YES", message = "the entry read reaches the flat global:\n$user")
        // And the sidecar machinery works through the flattened name.
        assertContains(user, "Verdict.__ktox_prop_wire[", message = "ctor-prop reads route via sidecar:\n$user")
    }

    @Test
    fun `a nested class constructs through its flat name`() {
        val (_, user) =
            transpileAll(
                "Factory.kt" to
                    """
                    object Factory {
                        class Thing(val x: Int)
                    }
                    """,
                "Maker.kt" to
                    """
                    fun make(): Factory.Thing = Factory.Thing(3)
                    """,
            )
        assertFalse(user.contains("Factory.Thing("), "the constructor qualifier must flatten:\n$user")
        assertContains(user, "Thing:new(3)")
    }

    @Test
    fun `an enum ENTRY read is not mistaken for a nested classifier`() {
        // KtEnumEntry IS-A KtClassOrObject in PSI: without its explicit exclusion the flatten
        // would strip the enum qualifier off every entry read in the program.
        val (lua) =
            transpileAll(
                "Weather.kt" to
                    """
                    enum class Weather(val wire: String) {
                        SUN("sun"),
                        RAIN("rain"),
                    }

                    fun sunny(w: Weather): Boolean = w == Weather.SUN
                    """,
            )
        assertContains(lua, "Weather.SUN", message = "the entry keeps its enum qualifier:\n$lua")
        assertTrue(
            !Regex("""(?m)==\s*SUN\b""").containsMatchIn(lua),
            "a bare entry name means the qualifier was wrongly stripped:\n$lua",
        )
    }

    @Test
    fun `a classifier nested in an enum body emits before the enum table`() {
        // The enum path deliberately skips transpileBodyDeclarations (entries are KtClass nodes),
        // which also dropped every non-entry classifier nested in an enum body — on both targets.
        val (lua) =
            transpileAll(
                "Kind.kt" to
                    """
                    enum class Kind {
                        A,
                        B,
                        ;

                        class Tag(val label: String)
                    }

                    fun probe(): String = Kind.Tag("t").label
                    """,
            )
        assertContains(lua, "function Tag:new", message = "the enum-nested class must emit:\n$lua")
        assertContains(lua, "Tag:new(\"t\")", message = "the reference reaches the flat global:\n$lua")
        assertTrue(
            lua.indexOf("function Tag:new") < lua.indexOf("Kind = {}"),
            "the sibling emits BEFORE the enum table (companion constants run at load):\n$lua",
        )
    }

    @Test
    fun `a local shadowing the outer name keeps its member access`() {
        val (lua) =
            transpileAll(
                "Shadow.kt" to
                    """
                    object Box {
                        class Lid(val on: Boolean)
                    }

                    class Carton(val Lid: Int)

                    fun read(): Int {
                        val Box = Carton(7)
                        return Box.Lid
                    }
                    """,
            )
        assertContains(lua, "Box.Lid", message = "the local's member read must survive:\n$lua")
    }
}
