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
 * pocket2 KTOX-ISSUES #14 + #29.
 */
class SuperCtorAndEnumTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-superctor-enum-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileFiles(vararg sources: Pair<String, String>): String {
        val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return transpiler.transpile(files.last(), allSourceFiles = files)
    }

    @Test
    fun `super-ctor named arguments land in declared parameter slots - issue 14`() {
        val lua =
            transpileFiles(
                "Test.kt" to
                    """
                    open class Base(val name: String, val level: Int = 1, val gold: Int = 0)

                    class Hero : Base(level = 5, name = "axe")
                    """,
            )
        assertContains(lua, "Base:new(\"axe\", 5)")
        assertFalse(lua.contains("Base:new(5, \"axe\")"), "source-order misbinding:\n$lua")
    }

    @Test
    fun `super-ctor interior omitted default becomes nil - issue 14`() {
        val lua =
            transpileFiles(
                "Test.kt" to
                    """
                    open class Base(val name: String, val level: Int = 1, val gold: Int = 0)

                    class Hero : Base(name = "axe", gold = 10)
                    """,
            )
        assertContains(lua, "Base:new(\"axe\", nil, 10)")
    }

    @Test
    fun `enum classes emit GLOBAL tables usable across files - issue 29`() {
        val lua =
            transpileFiles(
                "Element.kt" to
                    """
                    package game

                    enum class Element { GRASS, FIRE }
                    """,
                "Mode.kt" to
                    """
                    package mode

                    import game.Element

                    fun pick(): Element {
                        return Element.GRASS
                    }
                    """,
            )
        assertTrue(lua.contains("Element.GRASS"), "consumer reads the global:\n$lua")
        // The DECLARING file's emission is checked via its own transpile.
        val declaring =
            transpiler.transpile(
                File(tempDir, "Element.kt"),
                allSourceFiles = listOf(File(tempDir, "Element.kt")),
            )
        assertTrue(declaring.contains("Element = {}"), "enum table must be a global:\n$declaring")
        assertFalse(declaring.contains("local Element"), "no file-local enum table:\n$declaring")
    }
}
