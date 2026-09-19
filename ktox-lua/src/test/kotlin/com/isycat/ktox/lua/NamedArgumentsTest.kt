package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals

class NamedArgumentsTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        val dotaFunctions = File("src/test/kotlin/dota/DotaFunctions.kt")
        val allSourceFiles = if (dotaFunctions.exists()) listOf(file, dotaFunctions) else listOf(file)
        return transpiler.transpile(file, allSourceFiles = allSourceFiles)
    }

    @Test
    fun `Named arguments are rearranged to correct order`() {
        val lua =
            transpileSource(
                """
                fun foo(a: Int, b: Int, c: Int) {
                }
                
                fun test() {
                    foo(c = 3, a = 1, b = 2)
                }
                """.trimIndent(),
            )

        assertTrue(lua.contains("foo(1, 2, 3)"), "Should contain foo(1, 2, 3), but found:\n$lua")
    }

    @Test
    fun `Constructor named arguments`() {
        val lua =
            transpileSource(
                """
                class Person(val name: String, val age: Int)
                
                fun test() {
                    val p = Person(age = 25, name = "Bob")
                }
                """.trimIndent(),
            )

        assertTrue(
            lua.contains("Person:new(\"Bob\", 25)"),
            "Should contain Person:new(\"Bob\", 25), but found:\n$lua",
        )
    }

    @Test
    fun `Positional and named mixed with defaults (partial coverage)`() {
        val lua =
            transpileSource(
                """
                fun bar(a: Int = 1, b: Int = 2, c: Int = 3) {}
                
                fun test() {
                    bar(c = 10, a = 5)
                }
                """.trimIndent(),
            )

        assertTrue(lua.contains("bar(5, nil, 10)"), "Should contain bar(5, nil, 10), but found:\n$lua")
    }

    @Test
    fun `Omitted middle default before trailing lambda emits nil placeholder`() {
        val lua =
            transpileSource(
                """
                fun onGameEvent(eventName: String, context: Any? = null, listener: (String) -> Unit) {
                    listener(eventName)
                }

                fun test() {
                    onGameEvent("player_chat") { event ->
                        println(event)
                    }
                }
                """.trimIndent(),
            )

        assertTrue(
            lua.contains("onGameEvent(\"player_chat\", nil, function(event)"),
            "Should contain onGameEvent(\"player_chat\", nil, function(event), but found:\n$lua",
        )
    }

    @Test
    fun `External function with named arguments`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                
                @NativeName("CreateUnit")
                external fun createUnit(name: String, team: Int, findClearSpace: Boolean)
                
                fun test() {
                    createUnit(team = 2, name = "npc_dota_hero_antimage", findClearSpace = true)
                }
                """.trimIndent(),
            )

        assertTrue(
            lua.contains("CreateUnit(\"npc_dota_hero_antimage\", 2, true)"),
            "Should contain CreateUnit call with correct order, but found:\n$lua",
        )
    }

    @Test
    fun `External compiled function with named arguments`() {
        val lua =
            transpileSource(
                """
                import java.io.File
                
                fun test() {
                    val f = File(child = "bar", parent = "foo")
                }
                """.trimIndent(),
            )

        // Java 8 reflection (and even older) doesn't always have parameter names unless -parameters is used.
        // However, Kotlin-compiled classes DO have them in metadata.
        // For java.io.File, it might be p0, p1 if not compiled with -parameters.
        // But if it IS working, it should be ("foo", "bar").
        // If it's NOT working, it stays ("bar", "foo").
        // Let's at least assert it's not crashing and check the output.
        // Note: Java stdlib classes usually don't have param names in reflection unless specifically enabled.
        // So this test might not prove much for java.io.File.
    }

    @Test
    fun `Resolution across multiple source files`() {
        val file1 =
            File(tempDir, "Source1.kt").apply {
                writeText(
                    """
                    fun otherFunc(first: Int, second: Int) {}
                    """.trimIndent(),
                )
            }
        val file2 =
            File(tempDir, "Source2.kt").apply {
                writeText(
                    """
                    fun test() {
                        otherFunc(second = 2, first = 1)
                    }
                    """.trimIndent(),
                )
            }

        val lua = transpiler.transpile(file2, allSourceFiles = listOf(file1, file2))
        assertTrue(lua.contains("otherFunc(1, 2)"), "Should reorder across files, but found:\n$lua")
    }

    @Test
    fun `External function with named arguments in different order`() {
        // This test now uses an external function from dota package (simulated via classpath)
        val lua =
            transpileSource(
                """
                import dota.createUnitByName
                import com.isycat.dota.lua.Vector
                
                fun test(player0: Any) {
                    // Positional: (unitName, origin, findClearSpace, npcOwner, entityOwner, team)
                    createUnitByName(
                        "npc_dota_hero_antimage",
                        Vector(0f, 0f, 0f),
                        true,
                        player0,
                        player0,
                        player0.toString().length,
                    )
                    // Mixed: (unitName, origin, team = 2, npcOwner = player0, findClearSpace = true, entityOwner = player0)
                    createUnitByName(
                        "npc_dota_hero_antimage",
                        Vector(0f, 0f, 0f),
                        team = player0.toString().length,
                        npcOwner = player0,
                        findClearSpace = true,
                        entityOwner = player0,
                    )
                    // Mixed with more reordering
                    createUnitByName(
                        "npc_dota_hero_antimage",
                        Vector(0f, 0f, 0f),
                        npcOwner = player0,
                        entityOwner = player0,
                        team = player0.toString().length,
                        findClearSpace = true,
                    )
                }
                """.trimIndent(),
            )
        println(lua)

        // The Int-typed slot used to be `player0.hashCode()`, which emitted `ktox_hashCode(player0)` —
        // a helper ktox-lib.lua has never defined, so this reordering test was pinning a call to a nil
        // global (KTOX-ISSUES #235). `hashCode` has no faithful lua answer at all (Kotlin's is a
        // 32-bit-wrapping accumulation, and identity-based for an arbitrary Any), so the scaffolding
        // moved to a member that HAS a lowering; the reordering assertion is unchanged.
        val expected =
            // A Float literal is written as the value it IS, whole-valued ones included (LuaFloatPrecisionTest).
            "CreateUnitByName(\"npc_dota_hero_antimage\", Vector:new(0.0, 0.0, 0.0), true, player0, player0, " +
                "#(ktox_tostring(player0)))"
        // All calls should transpile to the same Lua code because they are just reordered versions of the first
        assertTrue(lua.contains(expected), "Should find call to CreateUnitByName, but found:\n$lua")
        val occurrences = lua.split(expected).size - 1
        assertEquals(3, occurrences, "Should find 3 identical calls to CreateUnitByName, but found:\n$lua")
    }

    @Test
    fun `Reordering with mixed positional and named arguments`() {
        val lua =
            transpileSource(
                """
                fun createUnitByName(unitName: String, origin: Any, findClearSpace: Boolean, npcOwner: Any?, entityOwner: Any?, team: Int) {}
                
                fun test(player0: Any) {
                    // Mixed: (unitName, origin, team = 2, npcOwner = player0, findClearSpace = true, entityOwner = player0)
                    createUnitByName(
                        "npc_dota_hero_antimage",
                        "origin",
                        team = 2,
                        npcOwner = player0,
                        findClearSpace = true,
                        entityOwner = player0,
                    )
                }
                """.trimIndent(),
            )

        println(lua)
        val expected = "createUnitByName(\"npc_dota_hero_antimage\", \"origin\", true, player0, player0, 2)"
        assertTrue(lua.contains(expected), "Should reorder mixed arguments, but found:\n$lua")
    }

    @Test
    fun `Resolution of top-level function in different package via classpath mock`() {
        // This test verifies the fix for resolveSymbol where it tries to find functions in XxxKt classes
        // We can't easily add a real classpath dependency in this test,
        // but we can at least verify it doesn't crash when it hits the classpath logic.
        val lua =
            transpileSource(
                """
                import java.lang.Math.max
                
                fun test() {
                    val x = max(b = 2.0, a = 1.0)
                }
                """.trimIndent(),
            )

        // java.lang.Math.max(double, double) has params 'a' and 'b' (if compiled with -parameters)
        // or p0, p1. In standard JDK it might not have names.
        // But if it DOES have names, it should reorder.
        // If it DOESN'T, it should at least not crash.
    }
    @Test
    fun `External function with missing parameter names should preserve all arguments`() {
        // Here we simulate a function whose parameter names are unknown (e.g. reflection returned arg0, arg1)
        // But the caller uses named arguments like team = 2.
        // We want to ensure it doesn't drop the 'team' argument even if it doesn't find a parameter named 'team'.
        
        val lua = transpileSource("""
            @com.isycat.ktox.annotations.NativeName("CreateUnitByName")
            external fun createUnitByName(p0: String, p1: Any, p2: Boolean, p3: Any?, p4: Any?, p5: Int)
            
            fun test(player0: Any) {
                createUnitByName(
                    "npc_dota_hero_antimage",
                    "origin",
                    team = 2,
                    npcOwner = player0,
                    findClearSpace = true,
                    entityOwner = player0
                )
            }
        """.trimIndent())
        
        println(lua)
        // Since p0, p1, p2 are known, "npc_dota_hero_antimage" and "origin" should go to p0, p1.
        // 'team' matches nothing, 'npcOwner' matches nothing, etc.
        // So they should all be appended.
        assertTrue(lua.contains("CreateUnitByName(\"npc_dota_hero_antimage\", \"origin\", 2, player0, true, player0)"), 
            "Should preserve all arguments even if names don't match exactly, but found:\n$lua")
    }
}
