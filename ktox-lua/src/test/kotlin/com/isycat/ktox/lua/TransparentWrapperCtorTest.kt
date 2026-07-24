package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #34: 1-arg constructor calls of explicitly-imported PROJECT classes were
 * silently unwrapped to their bare argument (`PocketBoard(p)` → `p`) because the old detection
 * treated any imported name it could not reflectively load as a typealias. Source declarations
 * now decide first ([com.isycat.ktox.core.KtoxResolution.transparentWrapperVerdict]); only real
 * transparent wrappers (value classes, fun-interface SAMs, typealiases of them) unwrap.
 */
class TransparentWrapperCtorTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-wrapper-ctor-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun srcFile(
        name: String,
        content: String,
    ): File = File(tempDir, name).apply { writeText(content.trimIndent()) }

    @Test
    fun `imported cross-package project class ctor is NOT unwrapped even with a classpath set`() {
        // A real (stdlib) classpath arms transpilerClassLoader — the exact condition under which
        // the old detection inferred "typealias" from the unloadable project class and unwrapped.
        val stdlibJar = File(Unit::class.java.protectionDomain.codeSource.location.toURI())
        KotlinToLuaTranspiler(classpath = listOf(stdlibJar)).use { armed ->
            val board =
                srcFile(
                    "PocketBoard2.kt",
                    """
                    package game.board

                    class PocketBoard(val player: String)
                    """,
                )
            val user =
                srcFile(
                    "User2.kt",
                    """
                    package game.mode

                    import game.board.PocketBoard

                    fun start(p: String): PocketBoard {
                        return PocketBoard(p)
                    }
                    """,
                )
            val lua = armed.transpile(user, allSourceFiles = listOf(board, user))
            assertTrue(
                lua.contains("PocketBoard:new(p)") || lua.contains("PocketBoard.new(p)"),
                "imported project-class ctor must construct even when a classpath is set:\n$lua",
            )
        }
    }

    @Test
    fun `imported cross-package project class ctor is NOT unwrapped`() {
        val board =
            srcFile(
                "PocketBoard.kt",
                """
                package game.board

                class PocketBoard(val player: String) {
                    fun size(): Int = 8
                }
                """,
            )
        val user =
            srcFile(
                "User.kt",
                """
                package game.mode

                import game.board.PocketBoard

                fun start(p: String): PocketBoard {
                    return PocketBoard(p)
                }
                """,
            )
        val lua = transpiler.transpile(user, allSourceFiles = listOf(board, user))
        assertTrue(
            lua.contains("PocketBoard:new(p)") || lua.contains("PocketBoard.new(p)"),
            "imported project-class ctor must construct, not unwrap to the bare argument:\n$lua",
        )
    }

    @Test
    fun `imported source value class ctor IS unwrapped`() {
        val handle =
            srcFile(
                "Handle.kt",
                """
                package game.types

                @JvmInline
                value class Handle(val raw: Int)
                """,
            )
        val user =
            srcFile(
                "User.kt",
                """
                package game.mode

                import game.types.Handle

                fun wrap(i: Int): Handle {
                    return Handle(i)
                }
                """,
            )
        val lua = transpiler.transpile(user, allSourceFiles = listOf(handle, user))
        assertTrue(
            !lua.contains("Handle:new") && !lua.contains("Handle.new"),
            "source value-class ctor must unwrap to its argument:\n$lua",
        )
        assertTrue(lua.contains("return i"), "the bare argument must pass through:\n$lua")
    }

    @Test
    fun `source typealias of a value class unwraps, typealias of a real class does not`() {
        val types =
            srcFile(
                "Types.kt",
                """
                package game.types

                @JvmInline
                value class Handle(val raw: Int)

                class Board(val player: String)

                typealias HandleAlias = Handle
                typealias BoardAlias = Board
                """,
            )
        val user =
            srcFile(
                "User.kt",
                """
                package game.mode

                import game.types.HandleAlias
                import game.types.BoardAlias

                fun wrap(i: Int): HandleAlias {
                    return HandleAlias(i)
                }

                fun make(p: String): BoardAlias {
                    return BoardAlias(p)
                }
                """,
            )
        val lua = transpiler.transpile(user, allSourceFiles = listOf(types, user))
        assertTrue(lua.contains("return i"), "value-class alias ctor must unwrap:\n$lua")
        assertTrue(
            lua.contains("BoardAlias:new(p)") || lua.contains("BoardAlias.new(p)") ||
                lua.contains("Board:new(p)") || lua.contains("Board.new(p)"),
            "real-class alias ctor must construct:\n$lua",
        )
    }

    @Test
    fun `same-package unimported project class ctor is NOT unwrapped`() {
        val board =
            srcFile(
                "Board.kt",
                """
                package game

                class Board(val player: String)
                """,
            )
        val user =
            srcFile(
                "User.kt",
                """
                package game

                fun make(p: String): Board {
                    return Board(p)
                }
                """,
            )
        val lua = transpiler.transpile(user, allSourceFiles = listOf(board, user))
        assertTrue(
            lua.contains("Board:new(p)") || lua.contains("Board.new(p)"),
            "same-package project-class ctor must construct:\n$lua",
        )
    }
}
