package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse

/**
 * A PROGRAM's own enum with renamed entries is NOT a native enum.
 *
 * `enum class ShopItemType { @NativeName("reserveUnit") RESERVE_UNIT }` renames what the entry is written as; the host
 * declares nothing, and ktox emits the enum itself — a table whose members hold those names, with the name and ordinal
 * tables that answer for them. The native-enum lowering is for the other shape, where the HOST declares the type (a
 * class-level `@NativeName`, as every engine enum has) and a value is the engine's own number.
 *
 * The lowering briefly claimed this shape too (765b219c, published and fixed the same night): it wrote `item ==
 * reserveUnit`, a global no VM defines, so every branch of the `when` it wrote was false and the `when` threw. pocket2
 * declares its ItemType, ItemName and EventLogEventType exactly this way.
 *
 * Asserted on the EMISSION rather than by running it: the shape needs the enum on the transpile's classpath (which is
 * what the lowering reads) and its table emitted by the module that declares it, and this suite transpiles one file at
 * a time. Two cross-module defects of that arrangement are open and unrelated to this one — see the session's notes.
 */
class ProgramEnumIsNotNativeTest {
    private fun transpile(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-program-enum").toFile()
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `comparing a program's enum reaches the enum, not a global named like its value`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.lua.fixtures.ShopItemType

                fun probe(item: ShopItemType): String = "" + (item == ShopItemType.RESERVE_UNIT)
                """,
            )
        assertFalse(lua.contains("== reserveUnit"), "emitted lua compares against a global:\n$lua")
        assertFalse(lua.contains("ShopItemType.RESERVE_UNIT ->"), "the native-enum lowering claimed it:\n$lua")
    }

    @Test
    fun `a name read on a program's enum is not lowered to a when over globals`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.lua.fixtures.ShopItemType

                fun probe(item: ShopItemType): String = item.name
                """,
            )
        // The lowering's shape: a chain of `if <global> then return "ENTRY"`. None of it belongs to a program's enum.
        assertFalse(lua.contains("if item == reserveUnit"), "the native-enum lowering claimed it:\n$lua")
        assertFalse(lua.contains("no ShopItemType entry has this value"), "the native-enum lowering claimed it:\n$lua")
    }
}
