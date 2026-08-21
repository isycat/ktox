package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Native-name resolution follows the RECEIVER's type.
 *
 * Overload arbitration re-queried the symbol index by bare NAME and took the first declaration whose
 * parameters matched, never consulting the receiver. The index answers in file-then-declaration
 * order, so the native name applied to every call site of a name was whichever same-named
 * declaration happened to be parsed first: an OVERRIDE carrying the engine binding lost to the
 * unannotated base it overrode, and moving the two declarations between files changed the emitted
 * call. Both outcomes ship a method name the receiver does not have, which a live handle answers
 * with nil.
 */
class LuaExternMemberBindingTest {
    private lateinit var tempDir: File

    private fun transpileFiles(
        mainName: String,
        files: Map<String, String>,
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val onDisk =
                files.mapValues { (name, source) ->
                    File(tempDir, name).apply { writeText(source.trimIndent()) }
                }
            val symbolIndex = transpiler.buildSymbolIndex(onDisk.values, sourceDirs = listOf(tempDir))
            transpiler.transpile(
                onDisk.getValue(mainName),
                symbolIndex = symbolIndex,
                allSourceFiles = onDisk.values,
            )
        } finally {
            transpiler.close()
        }
    }

    private fun transpile(source: String): String {
        tempDir = Files.createTempDirectory("ktox-lua-extern-member-binding").toFile()
        return transpileFiles("Test.kt", mapOf("Test.kt" to source))
    }

    @Test
    fun `an override's binding beats the base declaration it overrides`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("CBase")
                interface Base {
                    fun find(name: String): Int = externalSource()
                }

                @NativeName("CEngine")
                interface Engine : Base {
                    @NativeName("FindAbilityByName")
                    override fun find(name: String): Int = externalSource()
                }

                object R {
                    fun byEngine(e: Engine): Int = e.find("x")
                }
                """,
            )
        assertContains(
            lua,
            "e:FindAbilityByName(\"x\")",
            message = "the override nearest the receiver's type owns the call:\n$lua",
        )
        assertFalse(lua.contains("e:find("), "the base declaration's own name reaches nothing:\n$lua")
    }

    @Test
    fun `the base keeps its own name when the receiver is the base`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("CBase")
                interface Base {
                    @NativeName("FindBase")
                    fun find(name: String): Int = externalSource()
                }

                @NativeName("CEngine")
                interface Engine : Base {
                    @NativeName("FindEngine")
                    override fun find(name: String): Int = externalSource()
                }

                object R {
                    fun onBase(b: Base): Int = b.find("x")

                    fun onEngine(e: Engine): Int = e.find("x")
                }
                """,
            )
        assertContains(lua, "b:FindBase(\"x\")", message = "each receiver gets its OWN binding:\n$lua")
        assertContains(lua, "e:FindEngine(\"x\")", message = "each receiver gets its OWN binding:\n$lua")
    }

    @Test
    fun `overloads on the receiver's own interface keep their separate bindings`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("CEngine")
                interface Engine {
                    @NativeName("GetByIndex")
                    fun at(index: Int): Int = externalSource()

                    @NativeName("GetByName")
                    fun at(name: String): Int = externalSource()
                }

                object R {
                    fun a(e: Engine): Int = e.at(0)

                    fun b(e: Engine): Int = e.at("x")
                }
                """,
            )
        assertContains(lua, "e:GetByIndex(0)", message = "the Int overload keeps its own binding:\n$lua")
        assertContains(lua, "e:GetByName(\"x\")", message = "the String overload keeps its own binding:\n$lua")
    }

    @Test
    fun `file order does not decide which binding a call site gets`() {
        val base =
            """
            package t

            @com.isycat.ktox.annotations.NativeName("CBase")
            interface Base {
                fun find(name: String): Int = com.isycat.ktox.annotations.externalSource()
            }
            """
        val engine =
            """
            package t

            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource

            @NativeName("CEngine")
            interface Engine : Base {
                @NativeName("FindAbilityByName")
                override fun find(name: String): Int = externalSource()
            }
            """
        val rules =
            """
            package t

            object R {
                fun byEngine(e: Engine): Int = e.find("x")
            }
            """
        for (order in listOf(listOf("ABase.kt" to base, "BEngine.kt" to engine), listOf("AEngine.kt" to engine, "BBase.kt" to base))) {
            tempDir = Files.createTempDirectory("ktox-lua-extern-member-order").toFile()
            val files = (order + listOf("Rules.kt" to rules)).toMap()
            val lua = transpileFiles("Rules.kt", files)
            assertContains(
                lua,
                "e:FindAbilityByName(\"x\")",
                message = "parse order must not decide the binding (order ${order.map { it.first }}):\n$lua",
            )
        }
    }
}
