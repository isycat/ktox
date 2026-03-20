package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerApplyTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-apply-test").toFile()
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
    // apply
    // -------------------------------------------------------------------------

    @Test
    fun `apply with this-receiver block`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(box: Box): Box {
                return box.apply { this.value = 42 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(box)
                return ktox_apply(box, function(self)
                    return self.value = 42
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `apply with implicit this property access`() {
        val lua = transpileSource(
            """
            class Counter(var count: Int)
            fun test(c: Counter): Counter {
                return c.apply { count = 0 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(c)
                return ktox_apply(c, function(self)
                    return count = 0
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `apply returns self`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(): Box {
                return Box(1).apply { this.value = 99 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_apply(Box:new(1), function(self)
                    return self.value = 99
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `apply assigned to val`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(): Box {
                val box = Box(0).apply { this.value = 7 }
                return box
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local box = ktox_apply(Box:new(0), function(self)
                    return self.value = 7
                end)
                return box
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe apply`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(box: Box?): Box? {
                return box?.apply { this.value = 1 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(box)
                return box ~= nil and ktox_apply(box, function(self)
                    return self.value = 1
                end) or nil
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `apply does not emit colon call`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(box: Box): Box {
                return box.apply { this.value = 5 }
            }
            """.trimIndent()
        )
        assertFalse(lua.contains("box:apply"), "apply should not emit colon-call")
    }
}
