package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #24: a lambda whose LAST statement is an `if` with statement-bodied
 * branches emitted an and/or EXPRESSION chain containing raw statements — invalid lua
 * (`cond and match = u or ...`). Related face: assignment through an interface-declared
 * `var` emitted an accessor-form LHS (`self:getEntityId() = ...`) instead of a field write.
 */
class LambdaTailIfTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-lambda-tail-if-test").toFile()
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
    fun `lambda tail if with statement bodies emits a statement if`() {
        val lua =
            transpileSource(
                """
                class Registry {
                    var match: String? = null
                    var other: String? = null

                    fun scan(units: List<String>, cond: Boolean) {
                        units.forEach {
                            if (cond) {
                                match = it
                            } else {
                                other = it
                            }
                        }
                    }
                }
                """,
            )
        assertTrue(
            !lua.contains("and self.match") && !lua.contains("cond and self"),
            "statement-bodied tail if must not emit an and/or expression chain:\n$lua",
        )
        assertTrue(
            lua.contains("if cond then"),
            "statement-bodied tail if must emit a statement if:\n$lua",
        )
    }

    @Test
    fun `assignment through an interface-declared var emits a field write`() {
        val lua =
            transpileSource(
                """
                value class EntityIndex(val value: Int)

                interface HasEntity {
                    var entityId: EntityIndex
                }

                class Impl(override var entityId: EntityIndex) : HasEntity {
                    fun reset(next: EntityIndex) {
                        this.entityId = next
                    }
                }
                """,
            )
        assertTrue(
            lua.contains("self.entityId = next"),
            "interface-declared var assignment must be a plain field write:\n$lua",
        )
    }
}
