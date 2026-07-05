package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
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
}
