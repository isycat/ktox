package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A PROGRAM's own enum becomes the ENTRY's name in a string, EXECUTED on the V8 Panorama runs.
 *
 * Kotlin prints an enum by its entry name; ktox emits such an enum as an object whose members hold whatever the entry
 * is written as, so a string conversion printed THAT (the lua twin is LuaEnumStringFormTest). A CSS class or a key
 * built from an enum therefore read as the native name where Kotlin reads the entry's.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsEnumStringFormTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-enum-string").toFile()

    private fun run(source: String): String = runWith(null, source)

    private fun runWith(
        declaring: String?,
        source: String,
    ): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val parts = listOfNotNull(KtoxJsRuntime.all, declaring, js, "console.log(String(probe()));")
        val result = V8TestEngine.run(parts.joinToString(System.lineSeparator()))
        return if (result.exitCode == 0) result.output.trim() else error("probe failed: " + result.output + js)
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
        const ShopItemType = { RESERVE_UNIT: "reserveUnit", PRESTIGE_UNIT: "prestigeUnit" };
        ShopItemType.__ktox_name = { reserveUnit: "RESERVE_UNIT", prestigeUnit: "PRESTIGE_UNIT" };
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
                import com.isycat.ktox.js.fixtures.ShopItemType

                fun probe(): String {
                    val item = ShopItemType.RESERVE_UNIT
                    return "" + item + "," + listOf(ShopItemType.PRESTIGE_UNIT)
                }
                """,
            )
        assertEquals("RESERVE_UNIT,[PRESTIGE_UNIT]", actual)
    }
}
