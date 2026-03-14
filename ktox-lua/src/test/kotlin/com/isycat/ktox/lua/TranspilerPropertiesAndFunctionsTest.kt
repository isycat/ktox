package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for:
 *  2. Elvis `?:` support (correct handling of `false` values via `ktox_elvis`)
 *  4. `by lazy` delegates in Lua
 *  5. Backing fields (`field` keyword in getter/setter)
 */
class TranspilerPropertiesAndFunctionsTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-props-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    // -------------------------------------------------------------------------
    // Item 2: Elvis operator fix (ktox_elvis instead of fragile `a and a or b`)
    // -------------------------------------------------------------------------

    @Test
    fun `direct elvis operator uses ktox_elvis helper`() {
        val lua = transpileSource(
            """
            fun test(x: String?): String {
                return x ?: "default"
            }
            """.trimIndent(),
        )
        assertContains(lua, "ktox_elvis(x, \"default\")")
        assertFalse(lua.contains("x ~= nil and x or"), "must not emit fragile ternary pattern")
    }

    @Test
    fun `elvis on function call uses ktox_elvis helper`() {
        val lua = transpileSource(
            """
            fun test(): String {
                return getFoo() ?: "fallback"
            }
            """.trimIndent(),
        )
        assertContains(lua, "ktox_elvis(getFoo(), \"fallback\")")
    }

    // -------------------------------------------------------------------------
    // Item 4: `by lazy` in Lua (local property)
    // -------------------------------------------------------------------------

    @Test
    fun `local by lazy property emits cached function`() {
        val lua = transpileSource(
            """
            fun test(): Int {
                val expensive by lazy { computeIt() }
                return expensive()
            }
            """.trimIndent(),
        )
        // Should emit a lazy closure pattern
        assertContains(lua, "__expensive_value")
        assertContains(lua, "__expensive_init")
        assertContains(lua, "local function expensive()")
        assertContains(lua, "if not __expensive_init then")
        assertContains(lua, "computeIt()")
    }

    @Test
    fun `member by lazy property emits cached getter`() {
        val lua = transpileSource(
            """
            class Foo {
                val expensive: Int by lazy { computeIt() }
            }
            """.trimIndent(),
        )
        assertContains(lua, "__expensive_lazy")
        assertContains(lua, "function Foo:getExpensive()")
        assertContains(lua, "self.__expensive_lazy == nil")
        assertContains(lua, "self.__expensive_lazy = computeIt()")
        assertContains(lua, "return self.__expensive_lazy")
    }

    @Test
    fun `constructor emits lazy backing field initializer`() {
        val lua = transpileSource(
            """
            class Foo {
                val expensive: Int by lazy { computeIt() }
            }
            """.trimIndent(),
        )
        assertContains(lua, "self.__expensive_lazy = nil")
    }

    // -------------------------------------------------------------------------
    // Item 5: Backing fields (`field` keyword)
    // -------------------------------------------------------------------------

    @Test
    fun `getter using field keyword transpiles to self dot propName`() {
        val lua = transpileSource(
            """
            class Box {
                var width: Int = 0
                    get() = field * 2
            }
            """.trimIndent(),
        )
        assertContains(lua, "return self.width * 2")
    }

    @Test
    fun `setter using field keyword transpiles to self dot propName`() {
        val lua = transpileSource(
            """
            class Box {
                var width: Int = 0
                    set(value) { field = value / 2 }
            }
            """.trimIndent(),
        )
        assertContains(lua, "self.width = value / 2")
    }
}
