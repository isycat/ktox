package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #6: `@get:NativeName("IsServer") val isServer: Boolean` (a classpath
 * extern val global, the dota-lua-types pattern) must READ as the getter CALL `IsServer()`.
 * A bare `IsServer` token is the engine FUNCTION value — always truthy, so `if (isServer)`
 * silently did the wrong thing on clients.
 */
class ExternValGlobalTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        // The extern-val globals live in the compiled test-fixture classes (game.GlobalsKt).
        // Package-scanning resolution enumerates the transpiler classloader's own URLs, so the
        // fixture dir must be ON the classpath (parent delegation alone is not enumerable).
        val fixturesDir = File(game.CScriptHeroList::class.java.protectionDomain.codeSource.location.toURI())
        transpiler = KotlinToLuaTranspiler(classpath = listOf(fixturesDir))
        tempDir = Files.createTempDirectory("ktox-lua-extern-val-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `classpath extern val global reads as a getter CALL`() {
        val lua =
            transpileSource(
                """
                import game.isServer

                fun onThink(): Boolean {
                    if (isServer) {
                        return true
                    }
                    return false
                }
                """,
            )
        assertTrue(lua.contains("IsServer()"), "extern val read must CALL the getter:\n$lua")
        assertFalse(
            lua.contains(Regex("""IsServer[^(]|IsServer$""")),
            "no bare IsServer token (always-truthy function value):\n$lua",
        )
    }

    @Test
    fun `classpath extern val global reads as a call in expression position`() {
        val lua =
            transpileSource(
                """
                import game.worldMinX

                fun clampX(x: Float): Float {
                    return if (x < worldMinX) worldMinX else x
                }
                """,
            )
        assertTrue(lua.contains("GetWorldMinX()"), "extern val read must CALL the getter:\n$lua")
    }

    @Test
    fun `a top-level extern val declared in the program reads as a getter call and declares nothing`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                @get:NativeName("GetWorldMinX")
                val worldMinX: Float
                    external get

                fun clampX(x: Float): Float = if (x < worldMinX) worldMinX else x
                """,
            )
        assertTrue(lua.contains("GetWorldMinX()"), "an extern val read must call its getter:\n$lua")
        assertFalse(lua.contains(Regex("""GetWorldMinX[^(]|GetWorldMinX$""")), "no bare GetWorldMinX token:\n$lua")
        assertFalse(lua.contains("worldMinX ="), "the host provides the value; nothing is declared for it:\n$lua")
    }
}
