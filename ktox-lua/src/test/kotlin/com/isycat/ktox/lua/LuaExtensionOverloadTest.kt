package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * Top-level EXTENSIONS carry Kotlin's overloading, and resolve by the receiver's real type.
 *
 * An extension already emits its receiver INTO its name (`PocketUnit_getMove`), so the parameter
 * types go in beside it and overloads become the separate functions they always were. They used to
 * be refused outright, which sent authors off to invent `getMoveByIndex`/`getMoveByName` for a
 * distinction Kotlin had already made.
 *
 * The call side had the mirror gap: routing asked only a cheap same-file inference for the
 * receiver's type, so a name declared on several receivers refused any call whose receiver was a
 * lambda parameter — a receiver that is not unresolvable, merely one nobody asked the resolver
 * about. A receiver that genuinely cannot be typed still refuses, loudly: that one is an error, not
 * a guess.
 */
class LuaExtensionOverloadTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-extension-overload").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    private val overloadSource =
        """
        import com.isycat.ktox.annotations.NativeName
        import kotlin.reflect.KClass

        @NativeName("PocketUnit")
        interface PocketUnit

        @NativeName("PocketMove")
        interface PocketMove

        @JvmInline
        value class MoveId(val raw: String)

        fun PocketUnit.getMove(index: Int): String = "by-index:" + index

        fun PocketUnit.getMove(abilityName: String): String = "by-name:" + abilityName

        fun <T : PocketMove> PocketUnit.getMove(moveClass: KClass<T>): String = "by-class"

        fun PocketUnit.getMove(id: MoveId): String = "by-id:" + id.raw

        object Rules {
            fun byIndex(u: PocketUnit): String = u.getMove(0)

            fun byName(u: PocketUnit): String = u.getMove("thunder")

            fun byClass(u: PocketUnit): String = u.getMove(PocketMove::class)

            fun byId(u: PocketUnit): String = u.getMove(MoveId("m1"))
        }
        """

    @Test
    fun `extension overloads emit one function per parameter type`() {
        val lua = transpile(overloadSource)
        for (suffix in listOf("_Int", "_String", "_KClass", "_MoveId")) {
            assertContains(
                lua,
                "function PocketUnit_getMove$suffix(",
                message = "each overload owes its OWN function — lua has one slot per name:\n$lua",
            )
        }
        assertFalse(
            lua.contains("function PocketUnit_getMove("),
            "no unsuffixed function may exist beside the overloads — it would answer for whichever " +
                "loaded last:\n$lua",
        )
    }

    @Test
    fun `each call site reaches the overload its argument selects`() {
        val lua = transpile(overloadSource)
        assertContains(lua, "PocketUnit_getMove_Int(u, 0)", message = "the Int call:\n$lua")
        assertContains(lua, "PocketUnit_getMove_String(u, \"thunder\")", message = "the String call:\n$lua")
        assertContains(lua, "PocketUnit_getMove_KClass(u, ", message = "the KClass call:\n$lua")
        assertContains(lua, "PocketUnit_getMove_MoveId(u, ", message = "the value-class call:\n$lua")
    }

    @Test
    fun `every overload answers for itself at runtime`() {
        val lua = transpile(overloadSource)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(
            lua
                .lineSequence()
                .filterNot { it.startsWith("require(") || it.startsWith("ktox_require(") }
                .joinToString("\n"),
            "Test.lua",
        ).call()
        globals.load(
            """
            handle = {}
            r1 = Rules.byIndex(handle)
            r2 = Rules.byName(handle)
            r3 = Rules.byClass(handle)
            r4 = Rules.byId(handle)
            """.trimIndent(),
            "Probe.lua",
        ).call()
        assertEquals("by-index:0", globals.get("r1").tojstring(), "the Int overload runs its own body")
        assertEquals("by-name:thunder", globals.get("r2").tojstring(), "the String overload runs its own body")
        assertEquals("by-class", globals.get("r3").tojstring(), "the KClass overload runs its own body")
        assertEquals("by-id:m1", globals.get("r4").tojstring(), "the value-class overload runs its own body")
    }

    @Test
    fun `same-named extensions on unrelated receivers resolve through an inferred lambda parameter`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName

                @NativeName("PocketUnit")
                interface PocketUnit

                @NativeName("PocketMove")
                interface PocketMove

                val <T : PocketUnit> T.valid: T? get() = this

                val <T : PocketMove> T.valid: T? get() = this

                fun PocketUnit.dota(): Int = 1

                fun PocketMove.dota(): Int = 2

                object Rules {
                    fun units(us: List<PocketUnit>) {
                        us.forEach { unit -> sink(unit.valid) }
                    }

                    fun moves(ms: List<PocketMove>) {
                        ms.forEach { move -> sink(move.valid) }
                    }

                    fun unitCalls(us: List<PocketUnit>) {
                        us.forEach { unit -> sink(unit.dota()) }
                    }

                    fun moveCalls(ms: List<PocketMove>) {
                        ms.forEach { move -> sink(move.dota()) }
                    }

                    fun sink(x: Any?) {}
                }
                """,
            )
        // A lambda parameter's type comes from the collection — the resolver knows it, so neither
        // face may fall back to a bare member read (nil at runtime) or refuse the call.
        assertContains(lua, "PocketUnit_valid(unit)", message = "the property face resolves:\n$lua")
        assertContains(lua, "PocketMove_valid(move)", message = "…on both receivers:\n$lua")
        assertContains(lua, "PocketUnit_dota(unit)", message = "the call face resolves:\n$lua")
        assertContains(lua, "PocketMove_dota(move)", message = "…on both receivers:\n$lua")
        assertFalse(lua.contains("unit.valid"), "a bare field read of an extension answers nil:\n$lua")
        assertFalse(lua.contains("move.valid"), "a bare field read of an extension answers nil:\n$lua")
        assertFalse(lua.contains("unit:dota()"), "an extension is not a member of the receiver:\n$lua")
    }

    @Test
    fun `overloads on a PRIMITIVE receiver are kept apart too`() {
        val lua =
            transpile(
                """
                fun String.pad(width: Int): String = this + width

                fun String.pad(filler: String): String = this + filler

                object Rules {
                    fun a(s: String): String = s.pad(3)

                    fun b(s: String): String = s.pad("-")
                }
                """,
            )
        // A primitive receiver's prefix is the LANGUAGE's (`string_`), so only the suffix comes from
        // core — the two halves still have to meet on one name.
        assertContains(lua, "function string_pad_Int(", message = "the Int overload owes its own function:\n$lua")
        assertContains(lua, "function string_pad_String(", message = "…and so does the String one:\n$lua")
        assertContains(lua, "string_pad_Int(s, 3)", message = "the Int call site:\n$lua")
        assertContains(lua, "string_pad_String(s, \"-\")", message = "the String call site:\n$lua")
    }

    @Test
    fun `a receiver that genuinely cannot be typed is still refused loudly`() {
        val error =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import com.isycat.ktox.annotations.NativeName

                    @NativeName("PocketUnit")
                    interface PocketUnit

                    @NativeName("PocketMove")
                    interface PocketMove

                    fun PocketUnit.dota(): Int = 1

                    fun PocketMove.dota(): Int = 2

                    object Rules {
                        fun f() {
                            sink(mystery().dota())
                        }

                        fun sink(x: Int) {}
                    }
                    """,
                )
            }
        val message = error.message ?: ""
        assertContains(message, "dota", message = "the refusal names the extension: $message")
        assertContains(
            message,
            "could not be inferred",
            message = "guessing between receivers is worse than stopping: $message",
        )
    }
}
