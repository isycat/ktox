package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The SHAPE of two emissions pocket2's AI runs thousands of times per decision (2026-09-30): a `?.let` whose lambda a
 * `return` leaves, and an `if` a function or an accessor answers. Core rewrites both to the statements they mean
 * ([KtoxLoweringPass.inlineSafeScopeCalls], [KtoxLoweringPass.statementizeValueControlFlow]); what lua
 * renders then has no pcall, no thrown exit and no closure called in place. The conformance corpus (jumpinglet/,
 * returnedif/) says the rewrites ANSWER right; this says they happened.
 */
class LuaPlainJumpShapesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-plain-jumps").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `a return out of a safe let is a plain if and return`() {
        val lua =
            transpile(
                """
                class Lookups {
                    private val known = mutableMapOf<Int, String>()
                    fun lookUp(key: Int, find: () -> String): String {
                        known[key]?.let { return it }
                        val found = find()
                        known[key] = found
                        return found
                    }
                }
                """,
            )
        assertFalse("pcall" in lua, "no pcall around the function:\n$lua")
        assertFalse("__ktox_exit" in lua, "no thrown exit:\n$lua")
        assertFalse("ktox_let" in lua, "no lambda for the let:\n$lua")
        assertTrue("if __held0 ~= nil then" in lua && "return __held0" in lua, "the if the let means:\n$lua")
    }

    @Test
    fun `a return out of a safe let on a plain local reads the local`() {
        val lua =
            transpile(
                """
                fun firstLong(words: List<String>): String? {
                    for (w in words) {
                        val found = w.takeIf { it.length > 3 }
                        found?.let { return it.uppercase() }
                    }
                    return null
                }
                """,
            )
        assertFalse("pcall" in lua, "no pcall:\n$lua")
        assertTrue("if found ~= nil then" in lua, "the local itself is read:\n$lua")
    }

    @Test
    fun `a safe let as a statement is an if, jump or no jump`() {
        val lua =
            transpile(
                """
                class Tally {
                    var total = 0
                    fun add(x: Int?) {
                        x?.let { total += it }
                    }
                    fun note(word: String?) {
                        word?.also { total += it.length }
                    }
                }
                """,
            )
        assertFalse("ktox_safe_call" in lua || "ktox_let" in lua || "function(it)" in lua, "no lambda for a statement let:\n$lua")
        assertTrue("if x ~= nil then" in lua && "if word ~= nil then" in lua, "the if the let means:\n$lua")
    }

    @Test
    fun `an if a function or an accessor answers returns from each branch`() {
        val lua =
            transpile(
                """
                class Unit_(val alive: Boolean, val hp: Int)
                val Unit_.valid: Unit_?
                    get() = if (alive) this else null
                fun sign(n: Int): String = if (n < 0) "neg" else if (n == 0) "zero" else "pos"
                fun bucket(n: Int): Int = when {
                    n < 10 -> 1
                    else -> 2
                }
                """,
            )
        assertFalse("(function()" in lua, "no closure called in place:\n$lua")
        assertTrue("return self" in lua && "return nil" in lua, "the accessor's branches return:\n$lua")
        assertTrue("return \"neg\"" in lua && "return \"zero\"" in lua && "return \"pos\"" in lua, "each branch returns:\n$lua")
        assertTrue("return 1" in lua && "return 2" in lua, "the when's branches return:\n$lua")
    }

    @Test
    fun `an answered when with no else returns from its branches and throws from a written else`() {
        // Exhaustive over an enum to the frontend; answered at run time by a wire value the entries do not name, where
        // Kotlin's expression form throws NoWhenBranchMatchedException. Core writes that throw as the `else` and
        // statementizes the when with it: no closure called in place (pocket2 had 99 of them), and the fallback stays
        // LOUD (#150) as a branch of the if.
        val lua =
            transpile(
                """
                enum class Weather { SUN, RAIN }
                class Move {
                    fun heal(w: Weather): Int =
                        when (w) {
                            Weather.SUN -> 3
                            Weather.RAIN -> 1
                        }
                }
                """,
            )
        assertFalse("(function()" in lua, "no closure called in place:\n$lua")
        assertTrue("return 3" in lua && "return 1" in lua, "the when's branches return:\n$lua")
        assertTrue("NoWhenBranchMatchedException" in lua && "NoWhenBranchMatched: " in lua, "the loud else:\n$lua")
    }

    @Test
    fun `a conditional value the frontend types as never null nor false is the compact conditional`() {
        // `c and a or b` is unsound for a nil or false `a`; the frontend's type says when it cannot be either (core's
        // VALUE_NEVER_NULL_OR_FALSE), where a syntactic whitelist built a closure for every enum entry or construction
        // (pocket2: 83 locals of the shape).
        val lua =
            transpile(
                """
                enum class Status { TOXIC, POISON }
                @JvmInline
                value class Flag(val on: Boolean)
                fun pick(layers: Int, c: Boolean): String {
                    val status = if (layers > 1) Status.TOXIC else Status.POISON
                    val falsy = if (c) false else true
                    val flag = if (c) Flag(false) else Flag(true)
                    val absent: String? = if (c) null else "x"
                    return "" + status + falsy + flag.on + absent
                }
                """,
            )
        assertTrue("(layers > 1 and Status.TOXIC or Status.POISON)" in lua, "the enum entries take the compact form:\n$lua")
        assertTrue(lua.split("(function()").size - 1 == 3, "a Boolean, a value class of one and a null keep the closure:\n$lua")
    }
}
