package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Two inference gaps found while shaping boss-kit code:
 * - a BARE call to a source function (top-level or an enclosing object's member) in a mapping lambda
 *   must contribute its DECLARED return type as the chain's element type;
 * - ANY sole untyped named lambda param binds what the implicit `it` would (`takeIf { u -> … }`
 *   types `u` as the receiver) — the inference is positional, not keyed on the name `it`.
 */
class LambdaParamInferenceTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-lambda-param-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a bare member-call's declared return type flows as the mapped element type`() {
        val lua =
            transpile(
                """
                object Controller {
                    fun spawn(i: Int): BaseNPC? = null

                    fun sweep() {
                        (0 until 5).mapNotNull { spawn(it) }.forEach { it.removeSelf() }
                    }
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("it:RemoveSelf()"), "bare member-call return type must type the element:\n$lua")
    }

    @Test
    fun `a bare top-level call's declared return type flows as the mapped element type`() {
        val lua =
            transpile(
                """
                fun spawn(i: Int): BaseNPC? = null

                fun sweep() {
                    (0 until 5).mapNotNull { spawn(it) }.forEach { it.removeSelf() }
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("it:RemoveSelf()"), "bare top-level return type must type the element:\n$lua")
    }

    @Test
    fun `a named untyped takeIf param types as the receiver`() {
        val lua =
            transpile(
                """
                fun keep(unit: BaseNPC): BaseNPC? = unit.takeIf { u -> !u.isNull }
                """.trimIndent(),
            )
        assertTrue(lua.contains("u:IsNull()"), "takeIf's named param must type as the receiver:\n$lua")
    }
}
