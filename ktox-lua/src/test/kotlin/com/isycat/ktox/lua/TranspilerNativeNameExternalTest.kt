package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class TranspilerNativeNameExternalTest {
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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `NativeName on top-level external function uses native name`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                @NativeName("Msg")
                external fun msg(message: String)
                """.trimIndent(),
            )

        assertTrue(
            lua.contains("function Msg(message) end"),
            "Should contain function Msg declaration, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName on call to top-level external function uses native name`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                @NativeName("Msg")
                external fun msg(message: String)
                
                fun test() {
                    msg("hello")
                }
                """.trimIndent(),
            )

        val expected =
            """
            function test()
                Msg("hello")
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain Msg(\"hello\") call with proper indentation, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName on call to top-level function from classpath uses native name`() {
        // Mocking the behavior of having game.nessage in a game.NessageFunctionKt class
        val lua =
            transpileSource(
                """
                import game.nessage
                    
                fun main() {
                    nessage("hello")
                }
                """.trimIndent(),
            )

        val expected =
            """
            local function main()
                Nessage("hello")
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain Nessage(\"hello\") call with proper indentation, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName on call to top-level function via star import`() {
        val lua =
            transpileSource(
                """
                import game.*
                    
                fun main() {
                    nessage("hello")
                }
                """.trimIndent(),
            )

        val expected =
            """
            local function main()
                Nessage("hello")
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain Nessage(\"hello\") via star import, but found:\n$lua",
        )
    }


    @Test
    fun `NativeName on property call from classpath uses native name`() {
        val lua =
            transpileSource(
                """
                import game.CScriptHeroList
                    
                fun main() {
                    CScriptHeroList.getHero(0)
                }
                """.trimIndent(),
            )

        val expected =
            """
            local function main()
                CScriptHeroList:GetHero(0)
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain CScriptHeroList:GetHero(0) call with proper indentation, but found:\n$lua",
        )
    }
}
