package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An ABSTRACT property reads the same through the supertype whichever way the implementor backs it.
 *
 * EXECUTED, because the wrong answer was a nil and nothing else: a read typed as the interface
 * emitted a FIELD access, which a computed implementor does not have, so every getter-backed class
 * answered nil at every interface-typed use site — indistinguishable from a null value.
 */
class LuaAbstractPropertyAccessTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-abstract-property").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a field backed implementor reads through the interface`() {
        assertEquals(
            "field",
            probe(
                """
                interface HasName {
                    val name: String
                }

                class FieldBacked(override val name: String) : HasName

                fun readIt(x: HasName): String = x.name

                fun probe(): String = readIt(FieldBacked("field"))
                """,
            ),
        )
    }

    @Test
    fun `a getter backed implementor reads through the interface`() {
        assertEquals(
            "getter",
            probe(
                """
                interface HasName {
                    val name: String
                }

                class GetterBacked(private val n: String) : HasName {
                    override val name: String get() = n
                }

                fun readIt(x: HasName): String = x.name

                fun probe(): String = readIt(GetterBacked("getter"))
                """,
            ),
        )
    }

    @Test
    fun `both backings answer the same read site`() {
        assertEquals(
            "a/b",
            probe(
                """
                interface HasName {
                    val name: String
                }

                class FieldBacked(override val name: String) : HasName

                class GetterBacked(private val n: String) : HasName {
                    override val name: String get() = n
                }

                fun readIt(x: HasName): String = x.name

                fun probe(): String {
                    val all = listOf(FieldBacked("a"), GetterBacked("b"))
                    return all.joinToString("/") { readIt(it) }
                }
                """,
            ),
        )
    }

    @Test
    fun `an abstract class property reads through the base type`() {
        assertEquals(
            "f/g",
            probe(
                """
                abstract class Named {
                    abstract val name: String
                }

                class FieldBacked(override val name: String) : Named()

                class GetterBacked(private val n: String) : Named() {
                    override val name: String get() = n
                }

                fun readIt(x: Named): String = x.name

                fun probe(): String = readIt(FieldBacked("f")) + "/" + readIt(GetterBacked("g"))
                """,
            ),
        )
    }

    @Test
    fun `a var abstract property writes through the interface`() {
        assertEquals(
            "2",
            probe(
                """
                interface Counter {
                    var hits: Int
                }

                class FieldBacked(override var hits: Int) : Counter

                fun bump(c: Counter): Int {
                    c.hits = c.hits + 1
                    return c.hits
                }

                fun probe(): String = bump(FieldBacked(1)).toString()
                """,
            ),
        )
    }
}
