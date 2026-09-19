package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A PROGRAM's own enum becomes the ENTRY's name in a string, EXECUTED under LuaJ.
 *
 * Kotlin prints an enum by its entry name, always: `"$item"` is "RESERVE_UNIT". ktox emits such an enum as a table
 * whose members hold whatever the entry is written as — its `@NativeName` when it has one — so a string conversion
 * printed THAT ("reserveUnit"), and for an enum without one it printed the entry name only by coincidence of the two
 * being equal. The emitted enum already carries the name table this needs, which is what `.name` reads.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaEnumStringFormTest {
    private fun run(source: String): String = runWith(null, source)

    private fun runWith(
        declaring: String?,
        source: String,
    ): String {
        val dir = Files.createTempDirectory("ktox-lua-enum-string").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        declaring?.let { globals.load(it, "declaring.lua").call() }
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        return try {
            globals.load(body, "Test.lua").call()
            globals.get("probe").call().tojstring()
        } catch (e: Exception) {
            throw AssertionError("probe failed: ${e.message}\n--- Test.lua ---\n$body", e)
        }
    }

    @Test
    fun `an entry with a native name still prints the entry's name`() {
        val actual =
            run(
                """
                import com.isycat.ktox.annotations.NativeName

                enum class ItemType {
                    @NativeName("reserveUnit")
                    RESERVE_UNIT,

                    @NativeName("rareCandy")
                    RARE_CANDY,
                }

                fun probe(): String {
                    val item = ItemType.RESERVE_UNIT
                    return "" + item + "," + ItemType.RARE_CANDY + "," + item.toString() + ",${'$'}{item}"
                }
                """,
            )
        assertEquals("RESERVE_UNIT,RARE_CANDY,RESERVE_UNIT,RESERVE_UNIT", actual)
    }

    @Test
    fun `a list and a data class holding one print the entry's name`() {
        val actual =
            run(
                """
                import com.isycat.ktox.annotations.NativeName

                enum class Slot {
                    @NativeName("first")
                    FIRST,

                    @NativeName("second")
                    SECOND,
                }

                data class Pick(val slot: Slot, val rank: Int)

                fun probe(): String = "" + listOf(Slot.FIRST, Slot.SECOND) + "," + Pick(Slot.SECOND, 2)
                """,
            )
        assertEquals("[FIRST, SECOND],Pick(slot=SECOND, rank=2)", actual)
    }

    /**
     * The enum as ktox emits it for the module that DECLARES it: members named by the Kotlin entry name, each holding
     * what the entry is written as, plus the name table `.name` reads. A consumer's published module is exactly this.
     */
    private val declaringModule =
        """
        ShopItemType = {}
        ShopItemType.RESERVE_UNIT = "reserveUnit"
        ShopItemType.PRESTIGE_UNIT = "prestigeUnit"
        ShopItemType.__ktox_name = { [ShopItemType.RESERVE_UNIT] = "RESERVE_UNIT", [ShopItemType.PRESTIGE_UNIT] = "PRESTIGE_UNIT" }
        """.trimIndent()

    @Test
    fun `an enum that reaches the transpile only through a JAR emits what the same enum in source emits`() {
        // ShopItemType is on the test CLASSPATH and nothing here emits it - the arrangement every consumer has for a
        // published module, and the one a single-source test never reaches. The same Kotlin must emit the same thing
        // either way, against the table the declaring module wrote.
        val actual =
            runWith(
                declaringModule,
                """
                import com.isycat.ktox.lua.fixtures.ShopItemType

                fun probe(): String {
                    val item = ShopItemType.RESERVE_UNIT
                    return "" + item + "," + listOf(ShopItemType.PRESTIGE_UNIT)
                }
                """,
            )
        assertEquals("RESERVE_UNIT,[PRESTIGE_UNIT]", actual)
    }
}
