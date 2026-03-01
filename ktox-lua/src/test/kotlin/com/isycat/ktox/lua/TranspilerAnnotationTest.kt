package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerAnnotationTest {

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
    fun `ReplaceReferencesWithLiteral property is not emitted as Lua declaration`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            """.trimIndent()
        )
        assertFalse(lua.contains("DEMO_STOP ="), "Replaced property should not be emitted")
    }

    @Test
    fun `ReplaceReferencesWithLiteral replaces references in function body`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            fun registerEvent() {
                listenForEvent(DEMO_STOP)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function registerEvent()
                listenForEvent("demo_stop")
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `ReplaceReferencesWithLiteral replaces references in return statement`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            fun getKey(): String = DEMO_STOP
            """.trimIndent()
        )
        assertContains(
            lua, """
            function getKey()
                return "demo_stop"
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `ReplaceReferencesWithLiteral replaces references in class method`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            class EventBus {
                fun listen() {
                    subscribe(DEMO_STOP)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function EventBus:listen()
                subscribe("demo_stop")
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `multiple ReplaceReferencesWithLiteral properties all inline correctly`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            @ReplaceReferencesWithLiteral("npc_spawned")
            val NPC_SPAWNED: String = ""
            fun handle() {
                on(DEMO_STOP)
                on(NPC_SPAWNED)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function handle()
                on("demo_stop")
                on("npc_spawned")
            end
        """.trimIndent().trim()
        )
    }
}
