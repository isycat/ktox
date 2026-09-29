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
 * pocket2 KTOX-ISSUES #22 / #23 / #33 / #13 / #37 / #39 — the invalid-output batch: shapes
 * that emitted lua the VM rejects at load (or nil-global calls at runtime).
 */
class InvalidOutputShapesTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-invalid-shapes-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `return postfix increment runs the mutation in place and answers the old value - issue 22`() {
        val lua =
            transpileSource(
                """
                fun f(): Int {
                    var x = 0
                    return x++
                }
                """,
            )
        // The step runs in a closure called where it stands (core's STEP_VALUE_READ): the old value is kept, the
        // wrapped step stored, the old value answered.
        assertContains(lua, "local __ktox_old = x; x = ktox_wrap32(x + 1); return __ktox_old end)()")
        assertFalse(lua.contains("return x = "), "no assignment in return position:\n$lua")
    }

    @Test
    fun `return prefix decrement returns the new value - issue 22`() {
        val lua =
            transpileSource(
                """
                fun f(): Int {
                    var x = 5
                    return --x
                }
                """,
            )
        assertContains(lua, "x = ktox_wrap32(x - 1); return x end)()")
        assertFalse(lua.contains("return x = "), "no assignment in return position:\n$lua")
    }

    @Test
    fun `star-projected container is-check lowers to the runtime's shape tests - issue 23`() {
        val lua =
            transpileSource(
                """
                fun g(x: Any): Boolean {
                    return x is List<*> || x is Map<*, *>
                }
                """,
            )
        // A list and a map are told apart by their shapes (`type(x) == "table"` answered true for both, and for any
        // class instance), and a list from a set by the mark a set's array carries.
        assertContains(lua, "ktox_isKind(x, \"list\")")
        assertContains(lua, "ktox_isMapValue(x)")
        assertFalse(lua.contains("<"), "no generic arguments in lua output:\n$lua")
    }

    @Test
    fun `consecutive run blocks emit do-end scopes, not adjacent IIFEs - issue 33`() {
        val lua =
            transpileSource(
                """
                fun h() {
                    run { print("a") }
                    run { print("b") }
                }
                """,
            )
        assertContains(lua, "do")
        assertFalse(
            lua.contains("(function()"),
            "statement-position run{} must not emit an IIFE (Lua 5.1 ambiguous syntax):\n$lua",
        )
    }

    @Test
    fun `backtick member names bracket-quote at declaration and read - issue 13`() {
        val lua =
            transpileSource(
                """
                object Data {
                    val `5`: String = "five"
                }

                fun i(): String = Data.`5`
                """,
            )
        assertContains(lua, "Data[\"5\"] = \"five\"")
        assertContains(lua, "return Data[\"5\"]")
        assertFalse(lua.contains("Data.5"), "no dotted non-identifier members:\n$lua")
    }

    @Test
    fun `two-arg kotlin math min and max map to ktox_math - issue 37`() {
        val lua =
            transpileSource(
                """
                import kotlin.math.min
                import kotlin.math.max

                fun j(a: Float, b: Float): Float {
                    return min(a, b) + max(a, b)
                }
                """,
            )
        assertContains(lua, "ktox_math.min(a, b)")
        assertContains(lua, "ktox_math.max(a, b)")
    }

    @Test
    fun `contract blocks are compile-time only and emit nothing - issue 39`() {
        val lua =
            transpileSource(
                """
                import kotlin.contracts.ExperimentalContracts
                import kotlin.contracts.contract

                @OptIn(ExperimentalContracts::class)
                fun k(value: Any?): Boolean {
                    contract {
                        returns(true)
                    }
                    return value != null
                }
                """,
            )
        assertFalse(lua.contains("contract("), "contract{} must not survive into the output:\n$lua")
        assertTrue(lua.contains("return value ~= nil"), "the real body stays:\n$lua")
    }
}
