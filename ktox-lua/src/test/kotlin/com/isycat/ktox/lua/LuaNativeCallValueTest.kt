package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A call's value in Kotlin is ONE value. A native lua function can return several, and lua passes every one of them on
 * where a call is the last argument of another call or what a function returns: the second value filled the next
 * parameter. `list += native()` lowered to `ktox_add(list, native())` and became the index form of add (pocket2's
 * regression check found it), a set's add took the second value as its comparer, and a vararg took both. (A defaulted
 * trailing parameter was already safe: its omitted slot is passed as an explicit nil.) A native call's value is its
 * first result. Executed under LuaJ, with a native that returns two values; the expected value is the same Kotlin in
 * this JVM, where the binding answers its one value.
 */
class LuaNativeCallValueTest {
    private object Mirror {
        fun twoValues(): Int = 7

        fun sum(
            a: Int,
            b: Int = 100,
        ): Int = a + b

        fun count(vararg xs: Int): Int = xs.size

        fun direct(): Int = twoValues()

        fun probe(): String {
            val list = mutableListOf<Int>()
            list += twoValues()
            list.add(twoValues())
            val set = mutableSetOf(1)
            set.add(twoValues())
            return "" + list + "," + set.size + "," + sum(twoValues()) + "," + count(twoValues()) + "," +
                count(direct()) + "," + listOf(twoValues()).size
        }
    }

    @Test
    fun `a native call's value is its first result`() {
        val source =
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource

            @NativeName("two_values")
            fun twoValues(): Int = externalSource()

            fun sum(a: Int, b: Int = 100): Int = a + b

            fun count(vararg xs: Int): Int = xs.size

            fun direct(): Int = twoValues()

            fun probe(): String {
                val list = mutableListOf<Int>()
                list += twoValues()
                list.add(twoValues())
                val set = mutableSetOf(1)
                set.add(twoValues())
                return "" + list + "," + set.size + "," + sum(twoValues()) + "," + count(twoValues()) + "," +
                    count(direct()) + "," + listOf(twoValues()).size
            }
            """.trimIndent()
        val dir = Files.createTempDirectory("ktox-lua-native-value").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        // The native: returns two values, as lua functions may.
        globals.load("function two_values() return 7, 9 end", "native.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        val got = runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}" }
        assertEquals(Mirror.probe(), got, lua)
    }
}
