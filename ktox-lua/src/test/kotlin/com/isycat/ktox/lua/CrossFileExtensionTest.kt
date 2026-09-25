package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #16: extension-function call sites resolved only within the DECLARING
 * file, so a cross-file call to a primitive-receiver extension emitted a broken colon-call
 * (`receiver:toObject(...)`) instead of the mangled free-function call. Extensions now route
 * across every file visible under Kotlin's scoping rules; a name visible on several receiver
 * types disambiguates by the receiver's inferred type and rejects loudly when it can't.
 */
class CrossFileExtensionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-cross-file-ext-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    /** Writes each (name → source) pair and transpiles [mainName] with all files visible. */
    private fun transpile(
        mainName: String,
        files: Map<String, String>,
    ): String {
        val onDisk = files.mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
        val symbolIndex = transpiler.buildSymbolIndex(onDisk.values, sourceDirs = listOf(tempDir))
        return transpiler.transpile(
            onDisk.getValue(mainName),
            symbolIndex = symbolIndex,
            allSourceFiles = onDisk.values,
        )
    }

    @Test
    fun `cross-file primitive extension call emits the mangled free call and a require`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "StringExtensions.kt" to
                        """
                        fun String.shout(): String = this + "!"
                        """,
                    "Caller.kt" to
                        """
                        fun greet(name: String): String {
                            return name.shout()
                        }
                        """,
                ),
            )
        assertTrue(lua.contains("string_shout(name)"), "cross-file extension must route to the free call:\n$lua")
        assertTrue(lua.contains("ktox_require(\"StringExtensions\")"), "declaring file must be required:\n$lua")
    }

    @Test
    fun `cross-file class extension property routes to the free getter`() {
        // The colon getter this used to expect was the #247 miscompile: a metatable method a
        // networked receiver never carries. Cross-file the free face has the same obligation as
        // the primitive one above — the getter is a global defined in the OTHER file, so that
        // file has to be required.
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "Model.kt" to
                        """
                        class Unit2(val hp: Int)
                        val Unit2.doubledHp: Int get() = hp * 2
                        """,
                    "Caller.kt" to
                        """
                        fun report(u: Unit2): Int {
                            return u.doubledHp
                        }
                        """,
                ),
            )
        assertTrue(lua.contains("Unit2_doubledHp(u)"), "cross-file extension property must call the free getter:\n$lua")
        assertTrue(lua.contains("ktox_require(\"Model\")"), "declaring file must be required:\n$lua")
        assertFalse(lua.contains("u:doubledHp"), "cross-file extension property must not be colon dispatch:\n$lua")
    }

    @Test
    fun `same name on two receiver types picks by the receiver's inferred type`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "IntExtensions.kt" to
                        """
                        fun Int.pretty(): String = "#" + this
                        """,
                    "StringExtensions.kt" to
                        """
                        fun String.pretty(): String = "'" + this + "'"
                        """,
                    "Caller.kt" to
                        """
                        fun label(s: String): String {
                            return s.pretty()
                        }
                        """,
                ),
            )
        assertTrue(lua.contains("string_pretty(s)"), "typed receiver must pick the matching extension:\n$lua")
    }

    @Test
    fun `ambiguous extension on a receiver only the frontend can type routes by its choice`() {
        // No spelling-based rule types `a + b`; the frontend does, and its choice rides on the
        // call (CALL_EXTENSION_RECEIVER_BASE). This used to reject loudly — the honest answer
        // while nothing could type the receiver, and a wrong one now that something can.
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "IntExtensions.kt" to
                        """
                        fun Int.pretty(): String = "#" + this
                        """,
                    "StringExtensions.kt" to
                        """
                        fun String.pretty(): String = "'" + this + "'"
                        """,
                    "Caller.kt" to
                        """
                        fun label(a: Int, b: Int): String {
                            return (a + b).pretty()
                        }
                        """,
                ),
            )
        assertTrue(
            Regex("""\w+_pretty\(\(?ktox_wrap32\(a \+ b\)\)?\)""").containsMatchIn(lua) && !lua.contains(":pretty("),
            "the frontend's receiver type picks the Int extension's free face:\n$lua",
        )
    }

    @Test
    fun `private extensions in other files stay invisible`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "Hidden.kt" to
                        """
                        private fun String.shout(): String = this + "!"
                        """,
                    "Caller.kt" to
                        """
                        class Speaker {
                            fun shout(): String = "hi"
                        }
                        fun greet(s: Speaker): String {
                            return s.shout()
                        }
                        """,
                ),
            )
        assertTrue(lua.contains("s:shout()"), "member call must not route to a file-private extension:\n$lua")
    }
}
