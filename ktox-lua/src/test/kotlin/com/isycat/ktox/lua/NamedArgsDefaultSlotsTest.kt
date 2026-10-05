package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Named arguments that SKIP defaulted parameters must keep their declared slots, and generated
 * constructors must apply Kotlin default values — for source-defined classes AND for classes
 * consumed from a jar (resolved via Kotlin reflection metadata, not java reflection's `argN`).
 *
 * The real-world shape: `Announcement(token, name = bossToken)` from a shared-module jar emitted
 * `Announcement:new(token, bossToken)`, landing the name in the `value` slot.
 */
class NamedArgsDefaultSlotsTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-namedslots").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `named arg skipping defaults keeps its slot for a source-defined class`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val value2: Int = 0, val name: String = "")

            fun test(): Payload = Payload("t", name = "n")
            """.trimIndent(),
        )
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("Payload:new(\"t\", nil, nil, \"n\")"),
            "skipped defaulted slots must be explicit nils:\n$lua",
        )
    }

    @Test
    fun `named arg skipping defaults keeps its slot for a jar-classpath class`() {
        // symbolIndex marks the fixture as in-program (a sibling module's jar bundles its lua), so
        // it constructs normally — parameter names/defaults must come from Kotlin metadata.
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            import com.isycat.ktox.lua.fixtures.AnnouncePayload

            fun test(): AnnouncePayload = AnnouncePayload("t", name = "n")
            """.trimIndent(),
        )
        val lua =
            transpiler.transpile(
                file,
                symbolIndex =
                    mapOf("com.isycat.ktox.lua.fixtures.AnnouncePayload" to "fixtures/AnnouncePayload"),
                allSourceFiles = listOf(file),
            )
        assertTrue(
            lua.contains("AnnouncePayload:new(\"t\", nil, nil, \"n\")"),
            "jar-classpath callee params must resolve via Kotlin metadata:\n$lua",
        )
    }

    @Test
    fun `generated constructors apply Kotlin default values`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val name: String = "")
            """.trimIndent(),
        )
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("if value == nil then value = 0 end"),
            "ctor must apply numeric defaults:\n$lua",
        )
        assertTrue(
            lua.contains("if name == nil then name = \"\" end"),
            "ctor must apply string defaults:\n$lua",
        )
    }

    @Test
    fun `ctor default referencing a sibling param renders it as a bare local, not self`() {
        // The default runs before `self` exists; `min` is the parameter here, not `self.min`.
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            class Rng(val min: Int, val max: Int = min + 10)
            """.trimIndent(),
        )
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("if max == nil then max = ktox_wrap32(min + 10) end"),
            "sibling ctor param must be bare, not self.min:\n$lua",
        )
        assertFalse(lua.contains("max = self.min"), "must not read self before it exists:\n$lua")
    }

    @Test
    fun `super-call arg forwarding a val or var param renders it bare`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            open class Base(val a: Int)
            class Sub(val a: Int) : Base(a)
            """.trimIndent(),
        )
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("Base:new(a)"), "super arg must forward the bare param:\n$lua")
        assertFalse(lua.contains("Base:new(self.a)"), "must not read self before it exists:\n$lua")
    }

    @Test
    fun `ctor default referencing a get-NativeName sibling param renders it bare, not a getter call`() {
        // The param has a @get:NativeName getter, but inside the ctor default it is the bare parameter
        // value — self does not exist yet to call the getter on.
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            import com.isycat.ktox.annotations.NativeName

            class C(@get:NativeName("GetId") val id: Int, val other: Int = id + 1)
            """.trimIndent(),
        )
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("if other == nil then other = ktox_wrap32(id + 1) end"), "getter param must be bare:\n$lua")
        assertFalse(lua.contains("self:GetId"), "must not call the getter before self exists:\n$lua")
    }

    @Test
    fun `ctor default calling a member function fails loudly instead of self before self`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            class C(val x: Int = compute()) {
                fun compute(): Int = 42
            }
            """.trimIndent(),
        )
        assertFailsWith<com.isycat.ktox.core.KtoxUnsupportedException> {
            transpiler.transpile(file, allSourceFiles = listOf(file))
        }
    }

    @Test
    fun `a vararg constructor param gathers every argument it is given`() {
        // A ctor's last vararg takes lua's `...` and gathers it, as a function's does: listed by name, `VP("a", 1, 2)`
        // kept 1 and dropped the rest (varargconstructors in the conformance corpus runs it).
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            class VP(val name: String = "x", vararg val items: Int)
            """.trimIndent(),
        )
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("function VP:new(name, ...)"), "the constructor takes the vararg's arguments:\n$lua")
        assertTrue(lua.contains("local items = {...}"), "and gathers them:\n$lua")
        assertTrue(lua.contains("if name == nil then name = \"x\" end"), "non-vararg defaults still apply:\n$lua")
    }
}
