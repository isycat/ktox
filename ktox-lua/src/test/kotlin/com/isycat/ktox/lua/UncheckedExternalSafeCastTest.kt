package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxDiagnostics
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `as?` on a classifier the program never emits (an extern/engine class) — the cast is a
 * type-only pass-through no runtime can check, so it never yields null; the transpiler
 * surfaces that as a warning at the cast site, accepted with `@Suppress("UNCHECKED_CAST")`.
 */
class UncheckedExternalSafeCastTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File
    private val warnings = mutableListOf<String>()

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-unchecked-cast").toFile()
        warnings.clear()
        KtoxDiagnostics.consumer = { warnings.add(it) }
    }

    @After
    fun tearDown() {
        KtoxDiagnostics.consumer = { System.err.println(it) }
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `safe-cast to an external class is a pass-through and warns`() {
        val lua =
            transpileSource(
                """
                package t

                external class Handle {
                    fun isRealHero(): Boolean
                }

                fun f(x: Any?): Handle? = x as? Handle
                """,
            )
        // Today's lowering, pinned: no runtime guard exists to emit — the value passes through.
        assertFalse(lua.contains("ktox_as_instance"), "no runtime check can exist for an extern class:\n$lua")
        assertTrue(
            warnings.any { "as? Handle" in it && "t.Handle" in it },
            "the unchecked pass-through must be surfaced: $warnings",
        )
    }

    @Test
    fun `Suppress UNCHECKED_CAST accepts the cast silently`() {
        transpileSource(
            """
            package t

            external class Handle {
                fun isRealHero(): Boolean
            }

            @Suppress("UNCHECKED_CAST")
            fun f(x: Any?): Handle? = x as? Handle
            """,
        )
        assertTrue(warnings.isEmpty(), "a suppressed cast is deliberate: $warnings")
    }

    @Test
    fun `safe-cast to a transpiled class stays checked and silent`() {
        val lua =
            transpileSource(
                """
                package t

                class Real(val n: Int)

                fun f(x: Any?): Real? = x as? Real
                """,
            )
        assertTrue(lua.contains("ktox_as_instance"), "a source class cast keeps its runtime guard:\n$lua")
        assertTrue(warnings.isEmpty(), "a checked cast has nothing to warn about: $warnings")
    }
}
