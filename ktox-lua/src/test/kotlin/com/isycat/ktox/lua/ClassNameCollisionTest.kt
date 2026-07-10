package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * pocket2 KTOX-ISSUES #12: nested/private class scoping is ERASED — every class emits a flat
 * global, so two files with same-named helper classes silently clobber each other at require
 * time. Until classes get real lexical scoping, colliding emitted class names are rejected
 * loudly at transpile time.
 */
class ClassNameCollisionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-class-collision-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileFiles(vararg sources: Pair<String, String>): String {
        val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return transpiler.transpile(files.last(), allSourceFiles = files)
    }

    @Test
    fun `same-named helper classes in different files are rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileFiles(
                    "Timers.kt" to
                        """
                        package a

                        object Timers {
                            private class Entry(val t: Float)

                            fun make(): Float {
                                return Entry(1f).t
                            }
                        }
                        """,
                    "Queues.kt" to
                        """
                        package b

                        object Queues {
                            private class Entry(val id: Int)

                            fun make(): Int {
                                return Entry(2).id
                            }
                        }
                        """,
                )
            }
        assertContains(ex.message ?: "", "Entry")
    }

    @Test
    fun `unique class names transpile fine`() {
        val lua =
            transpileFiles(
                "Solo.kt" to
                    """
                    object Timers {
                        private class TimersEntry(val t: Float)

                        fun make(): Float {
                            return TimersEntry(1f).t
                        }
                    }
                    """,
            )
        assertContains(lua, "TimersEntry")
    }
}
