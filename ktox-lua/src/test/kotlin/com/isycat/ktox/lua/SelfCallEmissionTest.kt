package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #36 + #7 — the self-call emission family:
 * - a self-call to a method INHERITED from a source base class emitted a bare global
 *   (`register()` — nil), while same-class self-calls emitted `self:` correctly;
 * - a companion-object member called unqualified from an instance method emitted bare;
 * - an intra-class call to a hook the class itself OVERRIDES (interface-declared
 *   `@NativeName`) emitted the Kotlin name (`self:onDestroy()` — nil method), while calls
 *   to inherited-only hooks renamed correctly.
 */
class SelfCallEmissionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-selfcall-test").toFile()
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
    fun `self-call to a method inherited from a source base emits self-qualified`() {
        val lua =
            transpileFiles(
                "Base.kt" to
                    """
                    open class Base {
                        open fun register() {
                        }
                    }
                    """,
                "Sub.kt" to
                    """
                    class Sub : Base() {
                        fun boot() {
                            register()
                        }
                    }
                    """,
            )
        assertTrue(
            lua.contains("self:register()"),
            "inherited self-call must be self-qualified, not a bare global:\n$lua",
        )
    }

    @Test
    fun `companion member called from an instance method qualifies with the class name`() {
        val lua =
            transpileFiles(
                "Foo.kt" to
                    """
                    class Foo {
                        companion object {
                            fun helper(): Int = 1
                        }

                        fun use(): Int {
                            return helper()
                        }
                    }
                    """,
            )
        assertTrue(
            lua.contains("Foo.helper()"),
            "companion member call must qualify with the class name:\n$lua",
        )
    }

    @Test
    fun `self-call to an overridden NativeName hook uses the native name`() {
        val lua =
            transpileFiles(
                "Hook.kt" to
                    """
                    import com.isycat.ktox.annotations.NativeName

                    interface Hook {
                        @NativeName("OnDestroy")
                        fun onDestroy()
                    }
                    """,
                "Impl.kt" to
                    """
                    class Impl : Hook {
                        override fun onDestroy() {
                        }

                        fun cleanup() {
                            onDestroy()
                        }
                    }
                    """,
            )
        assertTrue(
            lua.contains("self:OnDestroy()"),
            "self-call to an overridden hook must use the native name:\n$lua",
        )
    }
}
