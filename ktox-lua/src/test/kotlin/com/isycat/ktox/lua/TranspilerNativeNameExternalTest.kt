package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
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

    @Test
    fun `NativeName get on classpath property uses getter function`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                val h = b.health
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("b:GetHealth()"), "Should call GetHealth() getter, got:\n$lua")
        assertFalse(lua.contains("b.health"), "Should not access field directly, got:\n$lua")
    }

    @Test
    fun `NativeName set on classpath property uses setter function`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                b.health = 200
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("b:SetHealth(200)"), "Should call SetHealth(200) setter, got:\n$lua")
        assertFalse(lua.contains("b.health"), "Should not assign field directly, got:\n$lua")
    }

    @Test
    fun `NativeName compound plusAssign on classpath property uses getter and setter`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                b.health += 25
            }
            """.trimIndent(),
        )
        assertTrue(
            lua.contains("b:SetHealth(b:GetHealth() + 25)"),
            "Should emit SetHealth(GetHealth() + 25), got:\n$lua",
        )
        assertFalse(lua.contains("ktox_plusAssign"), "Should not use ktox_plusAssign, got:\n$lua")
    }

    @Test
    fun `NativeName compound minusAssign on classpath property uses getter and setter`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                b.health -= 5
            }
            """.trimIndent(),
        )
        assertTrue(
            lua.contains("b:SetHealth(b:GetHealth() - 5)"),
            "Should emit SetHealth(GetHealth() - 5), got:\n$lua",
        )
    }

    @Test
    fun `NativeName on classpath property get-only uses getter function`() {
        val lua = transpileSource(
            """
            import game.CScriptHeroList
            fun test(h: CScriptHeroList) {
                val p = h.potato
                val p2 = h.potato2
                h.potato2 = "new"
                val p3 = h.potato3
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("h:GetPotato()"), "Should call GetPotato(), got:\n$lua")
        assertTrue(lua.contains("h:GetPotato2()"), "Should call GetPotato2(), got:\n$lua")
        assertTrue(lua.contains("h:SetPotato2(\"new\")"), "Should call SetPotato2(), got:\n$lua")
        assertTrue(lua.contains("h.potato3"), "potato3 has no NativeName, should be field access, got:\n$lua")
    }

    @Test
    fun `NativeName on explicit lambda parameter property uses native name`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(items: List<Base>) {
                items.forEach { b: Base ->
                    val h = b.health
                }
            }
            """.trimIndent(),
        )
        assertTrue(
            lua.contains("b:GetHealth()"),
            "Should call GetHealth() inside lambda with typed param, got:\n$lua",
        )
    }
}
