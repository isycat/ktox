package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * An import names a DECLARATION; only the file that declares it has a module. A member import
 * walked one segment up to find that file, which is enough for `import Object.member` and one
 * short for a COMPANION member (`X.Companion.NAME`): the walk found nothing and the require path
 * was built from the member FQN itself, emitting `ktox_require("battle/moves/beatup/Companion/
 * MAX_STRIKES")`. No such module exists, so the require threw and the whole file failed to load —
 * while every USE site of the constant was already correct (`beatup.MAX_STRIKES`).
 */
class CompanionMemberImportRequireTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-companion-import-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(
        mainName: String,
        files: Map<String, String>,
    ): String {
        val onDisk =
            files.mapValues { (name, source) ->
                File(tempDir, name).apply { writeText(source.trimIndent()) }
            }
        val symbolIndex = transpiler.buildSymbolIndex(onDisk.values, sourceDirs = listOf(tempDir))
        return transpiler.transpile(
            onDisk.getValue(mainName),
            symbolIndex = symbolIndex,
            allSourceFiles = onDisk.values,
        )
    }

    @Test
    fun `a companion member imported from its own file requires nothing`() {
        val lua =
            transpile(
                "Moves.kt",
                mapOf(
                    "Moves.kt" to
                        """
                        package moves

                        import moves.beatup.Companion.MAX_STRIKES

                        class beatup {
                            fun strikes(): Int = MAX_STRIKES

                            companion object {
                                const val MAX_STRIKES = 4
                            }
                        }
                        """,
                ),
            )
        assertFalse(
            lua.contains("Companion"),
            "a companion segment can never name a module:\n$lua",
        )
        assertFalse(
            lua.contains("ktox_require(\"moves/beatup"),
            "the import is of this file's own declaration — a self-require is a no-op at best:\n$lua",
        )
        assertTrue(lua.contains("beatup.MAX_STRIKES = 4"), "the constant still emits:\n$lua")
    }

    @Test
    fun `a companion member imported across files requires the declaring file`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "Limits.kt" to
                        """
                        package moves

                        class Limits {
                            companion object {
                                const val MAX_STRIKES = 4
                            }
                        }
                        """,
                    "Caller.kt" to
                        """
                        package moves

                        import moves.Limits.Companion.MAX_STRIKES

                        fun strikes(): Int = MAX_STRIKES
                        """,
                ),
            )
        assertTrue(
            lua.contains("ktox_require(\"Limits\")"),
            "the DECLARING file is the module a member import owes:\n$lua",
        )
        assertFalse(
            lua.contains("Companion"),
            "a companion segment can never name a module:\n$lua",
        )
    }

    @Test
    fun `a plain object member import still requires the declaring object's file`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "Config.kt" to
                        """
                        package cfg

                        object Config {
                            const val LIMIT = 7
                        }
                        """,
                    "Caller.kt" to
                        """
                        package cfg

                        import cfg.Config.LIMIT

                        fun limit(): Int = LIMIT
                        """,
                ),
            )
        assertTrue(
            lua.contains("ktox_require(\"Config\")"),
            "the one-level member-import walk this test guards must keep working:\n$lua",
        )
    }
}
