package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerRequireTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace)
    }

    @Test
    fun `import of project class emits require call`() {
        val lua = transpileSource(
            """
            import com.example.util.Utils
            fun doThing() {
                Utils.help()
            }
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("com/example/util/Utils")""")
    }

    @Test
    fun `import with alias emits bare require without local binding`() {
        val lua = transpileSource(
            """
            import com.example.util.Utils as U
            fun doThing() {
                U.help()
            }
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("com/example/util/Utils")""")
        assertFalse(lua.contains("local U ="), "alias should not produce a local binding")
    }

    @Test
    fun `kotlin stdlib import does not emit project require`() {
        val lua = transpileSource(
            """
            import kotlin.collections.List
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "stdlib import should not emit ktox_require for the package")
    }

    @Test
    fun `ktox annotation import does not emit project require`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "annotation import should not emit ktox_require")
    }

    @Test
    fun `java stdlib import does not emit project require`() {
        val lua = transpileSource(
            """
            import java.util.ArrayList
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "java import should not emit ktox_require")
    }

    @Test
    fun `wildcard import does not emit project require`() {
        val lua = transpileSource(
            """
            import com.example.util.*
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "wildcard import should not emit ktox_require")
    }

    @Test
    fun `multiple project imports emit multiple require calls`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            import com.example.io.Logger
            fun run() {
                val c = Calculator()
                val l = Logger()
            }
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("com/example/math/Calculator")""")
        assertContains(lua, """ktox_require("com/example/io/Logger")""")
    }

    @Test
    fun `require lines appear before declarations`() {
        val lua = transpileSource(
            """
            import com.example.util.Helper
            fun doThing() {}
            """.trimIndent()
        )
        val requireIdx = lua.indexOf("require(")
        val funcIdx = lua.indexOf("function doThing")
        assert(requireIdx < funcIdx) {
            "require() should appear before function declarations"
        }
    }

    @Test
    fun `rootNamespace strips prefix from require path`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """ktox_require("math/Calculator")""")
    }

    @Test
    fun `rootNamespace does not strip imports outside the namespace`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            import com.other.Lib
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """ktox_require("math/Calculator")""")
        assertContains(lua, """ktox_require("com/other/Lib")""")
    }

    @Test
    fun `rootNamespace exact match strips everything leaving just class name`() {
        val lua = transpileSource(
            """
            import com.example.Main
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """ktox_require("Main")""")
    }

    @Test
    fun `empty rootNamespace emits full require path`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            fun run() {}
            """.trimIndent(),
            rootNamespace = "",
        )
        assertContains(lua, """ktox_require("com/example/math/Calculator")""")
    }

    // -------------------------------------------------------------------------
    // Symbol index - function import remapping
    // -------------------------------------------------------------------------

    private fun transpileSourceWithIndex(source: String, symbolIndex: Map<String, String>): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, symbolIndex = symbolIndex)
    }

    @Test
    fun `function import is remapped to its containing file via symbol index`() {
        val index = mapOf(
            "com.example.features.demoControlFlow" to "features/ControlFlowDemo",
        )
        val lua = transpileSourceWithIndex(
            """
            import com.example.features.demoControlFlow
            fun run() {
                demoControlFlow()
            }
            """.trimIndent(),
            symbolIndex = index,
        )
        assertContains(lua, """ktox_require("features/ControlFlowDemo")""")
        assertFalse(lua.contains("""require("features/demoControlFlow")"""),
            "should not require the function name as a file")
        assertFalse(lua.contains("""ktox_require("features/demoControlFlow")"""),
            "should not ktox_require the function name as a file")
    }

    @Test
    fun `two imports from the same file emit only one require`() {
        val index = mapOf(
            "com.example.features.demoControlFlow" to "features/ControlFlowDemo",
            "com.example.features.demoStringTemplate" to "features/ControlFlowDemo",
        )
        val lua = transpileSourceWithIndex(
            """
            import com.example.features.demoControlFlow
            import com.example.features.demoStringTemplate
            fun run() {}
            """.trimIndent(),
            symbolIndex = index,
        )
        val count = lua.lines().count { it.trim() == """ktox_require("features/ControlFlowDemo")""" }
        assert(count == 1) { "Expected exactly 1 require, got $count" }
    }

    @Test
    fun `class import and function import from same file deduplicate to one require`() {
        val index = mapOf(
            "com.example.features.Animal" to "features/Animal",
            "com.example.features.demoInheritance" to "features/Animal",
        )
        val lua = transpileSourceWithIndex(
            """
            import com.example.features.Animal
            import com.example.features.demoInheritance
            fun run() {}
            """.trimIndent(),
            symbolIndex = index,
        )
        val count = lua.lines().count { it.trim() == """ktox_require("features/Animal")""" }
        assert(count == 1) { "Expected exactly 1 require, got $count" }
    }

    @Test
    fun `import not in symbol index falls back to fqn path`() {
        // Empty symbol index -> falls back to FQN-based path (class name uppercase)
        val lua = transpileSourceWithIndex(
            """
            import com.example.util.Utils
            fun run() {}
            """.trimIndent(),
            symbolIndex = emptyMap(),
        )
        assertContains(lua, """ktox_require("com/example/util/Utils")""")
    }
}
