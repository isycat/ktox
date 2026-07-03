package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Constructing a CLASSPATH-ONLY Kotlin data class (a types-jar value shape, e.g. an engine-event
 * payload) must render as a TABLE LITERAL - the class definition never reaches the emitted
 * program, so `X:new(...)` would index a nil global at runtime.
 */
class LuaExternalDataLiteralTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-ext-data-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `construction renders a table literal keyed by param names`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.lua.fixtures.LinkPayload

                fun fire(send: (Any) -> Unit) {
                    send(LinkPayload("item_x", true, 1))
                    send(LinkPayload(shop = 2, link = "y", nav = false))
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("{ link = \"item_x\", nav = true, shop = 1 }"), "table literal expected:\n$lua")
        assertTrue(lua.contains("{ shop = 2, link = \"y\", nav = false }"), "named args must keep their keys:\n$lua")
        assertFalse(lua.contains("LinkPayload:new"), "the class must never be constructed:\n$lua")
    }

    @Test
    fun `an index-known classpath class constructs normally`() {
        // A sibling module's jar bundles its transpiled output; the symbol index knows the FQN, so
        // the class IS in the program and ordinary construction stands.
        val file = File(tempDir, "Indexed.kt")
        file.writeText(
            """
            import com.isycat.ktox.lua.fixtures.LinkPayload

            fun fire(send: (Any) -> Unit) {
                send(LinkPayload("item_x", true, 1))
            }
            """.trimIndent(),
        )
        val lua =
            transpiler.transpile(
                file,
                symbolIndex = mapOf("com.isycat.ktox.lua.fixtures.LinkPayload" to "fixtures/LinkPayload"),
                allSourceFiles = listOf(file),
            )
        assertTrue(
            lua.contains("LinkPayload:new(\"item_x\", true, 1)"),
            "index-known classes must construct normally:\n$lua",
        )
    }
}
