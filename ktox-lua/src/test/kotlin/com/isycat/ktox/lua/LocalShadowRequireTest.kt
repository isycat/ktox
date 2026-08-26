package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Same-package require emission vs Kotlin shadowing: a LOCAL (or member) named after a sibling
 * file's top-level global never reaches that global, so it must not emit a require — spurious
 * requires manufactured CYCLES (an engine local named after a DSL global pulled the DSL file in,
 * which genuinely required the engine back, and the half-loaded module broke at runtime).
 */
class LocalShadowRequireTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-shadow-require-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    /** Writes each (name → source) pair and transpiles [mainName] with all files visible. */
    private fun transpile(
        mainName: String,
        files: Map<String, String>,
    ): String {
        val onDisk = files.mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
        val symbolIndex = transpiler.buildSymbolIndex(onDisk.values, sourceDirs = listOf(tempDir))
        return transpiler.transpile(
            onDisk.getValue(mainName),
            symbolIndex = symbolIndex,
            allSourceFiles = onDisk.values,
        )
    }

    @Test
    fun `a local shadowing a sibling global emits no require for its file`() {
        val lua =
            transpile(
                "Engine.kt",
                mapOf(
                    "Ambient.kt" to
                        """
                        fun objective(id: String): String = id
                        """,
                    "Engine.kt" to
                        """
                        class Engine {
                            fun run(): String {
                                val objective = "local"
                                return objective + "!"
                            }
                        }
                        """,
                ),
            )
        assertTrue(
            !lua.contains("ktox_require(\"Ambient\")"),
            "a shadowed name never reaches the sibling global — no require:\n$lua",
        )
    }

    @Test
    fun `an unshadowed use of the same name elsewhere keeps the require`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "Ambient.kt" to
                        """
                        fun objective(id: String): String = id
                        """,
                    "Caller.kt" to
                        """
                        class Engine {
                            fun run(): String {
                                val objective = "local"
                                return objective
                            }
                        }
                        fun outside(): String = objective("real")
                        """,
                ),
            )
        assertTrue(
            lua.contains("ktox_require(\"Ambient\")"),
            "a genuine global reference must keep the require:\n$lua",
        )
    }

    @Test
    fun `a member function shadowing a sibling global emits no require`() {
        val lua =
            transpile(
                "Talker.kt",
                mapOf(
                    "Sections.kt" to
                        """
                        fun node(id: String): String = id
                        """,
                    "Talker.kt" to
                        """
                        class Talker {
                            fun node(id: String): String = id + "!"
                            fun speak(): String = node("self")
                        }
                        """,
                ),
            )
        assertTrue(
            !lua.contains("ktox_require(\"Sections\")"),
            "a bare self-member call never reaches the sibling global — no require:\n$lua",
        )
    }
}
