package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The SPLIT extern face: a PURE interface names the members game rules call and no engine method at
 * all, and an extern sub-interface binds each one to the engine's own name.
 *
 * Both halves are forced. The pure interface must stay clean of engine names, because naming one
 * there is what the split exists to prevent. And the binding cannot be a rename on the pure side
 * either: callers hold the BASE type, so a rename there makes every call through the base
 * unresolvable.
 *
 * So the binding lives one level DOWN, and a call site holding the pure face has to walk down to
 * find it. Until it did, `u.alive` emitted `u:getAlive()` — a method no engine handle has, answering
 * nil with no error, which is the extern-default defect one level up. Overloads make it
 * per-SIGNATURE work: `getMove(Int)` and `getMove(String)` bind to DIFFERENT engine methods.
 */
class LuaSplitExternFaceTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-split-extern-face").toFile()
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

    /** The pure face and the engine face in SEPARATE files, as the split is meant to be kept. */
    private val splitFiles =
        mapOf(
            "PocketUnit.kt" to
                """
                package game

                @com.isycat.ktox.annotations.NativeName("PocketUnit")
                interface PocketUnit {
                    val alive: Boolean
                    val id: Int

                    fun getMove(index: Int): PocketMove?

                    fun getMove(abilityName: String): PocketMove?
                }

                @com.isycat.ktox.annotations.NativeName("PocketMove")
                interface PocketMove {
                    val moveId: String
                }
                """,
            "DotaPocketUnit.kt" to
                """
                package game

                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("PocketUnit")
                interface DotaPocketUnit : PocketUnit {
                    @NativeName("IsAlive")
                    override val alive: Boolean get() = externalSource()

                    @NativeName("GetEntityIndex")
                    override val id: Int get() = externalSource()

                    @NativeName("GetAbilityByIndex")
                    override fun getMove(index: Int): DotaPocketMove? = externalSource()

                    @NativeName("FindAbilityByName")
                    override fun getMove(abilityName: String): DotaPocketMove? = externalSource()
                }

                @NativeName("PocketMove")
                interface DotaPocketMove : PocketMove {
                    @NativeName("GetAbilityName")
                    override val moveId: String get() = externalSource()
                }
                """,
            "Rules.kt" to
                """
                package game

                object Rules {
                    fun alive(u: PocketUnit): Boolean = u.alive

                    fun id(u: PocketUnit): Int = u.id

                    fun byName(u: PocketUnit): PocketMove? = u.getMove("thunder")

                    fun byIndex(u: PocketUnit): PocketMove? = u.getMove(0)

                    fun firstMoveId(u: PocketUnit): String? = u.getMove(0)?.moveId
                }
                """,
        )

    /**
     * The shape pocket2 actually has: the engine face answers the pure member with a real BODY that
     * DELEGATES to a bound engine method, rather than binding the pure member directly. The body
     * already emits as the sub-interface's free function, so the pure-face call has to route there.
     */
    private val delegatingFiles =
        mapOf(
            "PocketUnit.kt" to
                """
                package game

                @com.isycat.ktox.annotations.NativeName("PocketUnit")
                interface PocketUnit {
                    val id: Int

                    fun getMove(index: Int): String?

                    fun getMove(abilityName: String): String?
                }
                """,
            "DotaPocketUnit.kt" to
                """
                package game

                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("PocketUnit")
                interface DotaPocketUnit : PocketUnit {
                    @NativeName("GetAbilityByIndex")
                    fun getAbilityByIndex(index: Int): String? = externalSource()

                    @NativeName("FindAbilityByName")
                    fun findAbilityByName(abilityName: String): String? = externalSource()

                    @NativeName("GetEntityIndex")
                    val entityIndex: Int get() = externalSource()

                    override fun getMove(index: Int): String? = this.getAbilityByIndex(index)

                    override fun getMove(abilityName: String): String? = this.findAbilityByName(abilityName)

                    override val id: Int get() = this.entityIndex + 1
                }
                """,
            "Rules.kt" to
                """
                package game

                object Rules {
                    fun id(u: PocketUnit): Int = u.id

                    fun byName(u: PocketUnit): String? = u.getMove("thunder")

                    fun byIndex(u: PocketUnit): String? = u.getMove(0)
                }
                """,
        )

    @Test
    fun `a pure-face call routes to the sub-interface's body when it delegates`() {
        val lua = transpile("Rules.kt", delegatingFiles)
        // Lua has no overloading, so the two `getMove` bodies cannot share one free-function name —
        // the parameter type is written into it, and the call site reads the same list the emitter did.
        assertContains(
            lua,
            "DotaPocketUnit_getMove_String(u, \"thunder\")",
            message = "a delegating override answers through the sub-interface's free function:\n$lua",
        )
        assertContains(
            lua,
            "DotaPocketUnit_getMove_Int(u, 0)",
            message = "…and the other overload gets its OWN function, not the same one:\n$lua",
        )
        assertContains(lua, "DotaPocketUnit_getId(u)", message = "and for the property face too:\n$lua")
        assertFalse(lua.contains("u:getMove("), "the pure method name reaches nothing on a handle:\n$lua")
        assertFalse(lua.contains("u:getId()"), "the pure accessor name reaches nothing on a handle:\n$lua")
        assertContains(
            lua,
            "ktox_require(\"DotaPocketUnit\")",
            message = "the caller names that interface nowhere and still owes its module:\n$lua",
        )
    }

    @Test
    fun `the delegating shape runs on a bare engine handle`() {
        val lua = transpile("Rules.kt", delegatingFiles)
        val engine = transpile("DotaPocketUnit.kt", delegatingFiles)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        for ((name, source) in listOf("DotaPocketUnit.lua" to engine, "Rules.lua" to lua)) {
            globals.load(
                source
                    .lineSequence()
                    .filterNot { it.startsWith("require(") || it.startsWith("ktox_require(") }
                    .joinToString("\n"),
                name,
            ).call()
        }
        globals.load(
            """
            handle = {}
            function handle:GetEntityIndex() return 41 end
            function handle:FindAbilityByName(name) return "by-name:" .. name end
            function handle:GetAbilityByIndex(i) return "by-index:" .. i end

            idResult = Rules.id(handle)
            byNameResult = Rules.byName(handle)
            byIndexResult = Rules.byIndex(handle)
            """.trimIndent(),
            "Probe.lua",
        ).call()

        assertEquals(42, globals.get("idResult").toint(), "the delegating property body must run on the handle")
        assertEquals("by-name:thunder", globals.get("byNameResult").tojstring(), "the String overload delegates")
        assertEquals("by-index:0", globals.get("byIndexResult").tojstring(), "the Int overload delegates")
    }

    @Test
    fun `a non-engine implementor of the pure face keeps its own member`() {
        val lua =
            transpile(
                "Rules.kt",
                splitFiles +
                    mapOf(
                        "Sim.kt" to
                            """
                            package game

                            class SimUnit : PocketUnit {
                                override val alive: Boolean get() = true

                                override val id: Int get() = 7

                                override fun getMove(index: Int): PocketMove? = null

                                override fun getMove(abilityName: String): PocketMove? = null
                            }
                            """,
                        "Rules.kt" to
                            """
                            package game

                            object Rules {
                                fun engineAlive(u: PocketUnit): Boolean = u.alive

                                fun simAlive(s: SimUnit): Boolean = s.alive

                                fun simMove(s: SimUnit): PocketMove? = s.getMove("thunder")
                            }
                            """,
                    ),
            )
        assertContains(lua, "u:IsAlive()", message = "the pure-face call still reaches the engine:\n$lua")
        assertContains(
            lua,
            "s:getAlive()",
            message = "a plain Kotlin implementor keeps the member IT emits — the engine name is nil on it:\n$lua",
        )
        assertContains(lua, "s:getMove(\"thunder\")", message = "…and the same for its methods:\n$lua")
        assertFalse(lua.contains("s:IsAlive()"), "the engine rename must not leak onto an unrelated receiver:\n$lua")
        assertFalse(
            lua.contains("s:FindAbilityByName("),
            "the engine rename must not leak onto an unrelated receiver:\n$lua",
        )
    }

    @Test
    fun `declaration order does not decide the binding`() {
        // The engine face parsed FIRST, then the pure face — the mirror of `splitFiles`, which the
        // other tests transpile with the pure file first. Both must emit the same call.
        val reversed =
            linkedMapOf(
                "ADotaPocketUnit.kt" to splitFiles.getValue("DotaPocketUnit.kt"),
                "BPocketUnit.kt" to splitFiles.getValue("PocketUnit.kt"),
                "Rules.kt" to splitFiles.getValue("Rules.kt"),
            )
        val lua = transpile("Rules.kt", reversed)
        assertContains(lua, "u:IsAlive()", message = "file order must not decide the binding:\n$lua")
        assertContains(lua, "u:FindAbilityByName(\"thunder\")", message = "…nor the overload:\n$lua")
        assertContains(lua, "u:GetAbilityByIndex(0)", message = "…nor the other overload:\n$lua")
    }

    @Test
    fun `a pure-face call reaches the engine method the sub-interface binds`() {
        val lua = transpile("Rules.kt", splitFiles)
        assertContains(lua, "u:IsAlive()", message = "the pure read must land on the engine method:\n$lua")
        assertContains(lua, "u:GetEntityIndex()", message = "…and so must the second property:\n$lua")
        assertFalse(lua.contains("u:getAlive()"), "no engine handle carries the pure member's own name:\n$lua")
        assertFalse(lua.contains("u:getId()"), "no engine handle carries the pure member's own name:\n$lua")
        assertFalse(lua.contains("u:getMove("), "the pure method name reaches nothing on a handle:\n$lua")
    }

    @Test
    fun `overloads of one name resolve to their own engine methods`() {
        val lua = transpile("Rules.kt", splitFiles)
        assertContains(
            lua,
            "u:FindAbilityByName(\"thunder\")",
            message = "the String overload binds to FindAbilityByName:\n$lua",
        )
        assertContains(
            lua,
            "u:GetAbilityByIndex(0)",
            message = "the Int overload binds to GetAbilityByIndex:\n$lua",
        )
    }

    @Test
    fun `the narrowed return type does not disturb a chained call`() {
        val lua = transpile("Rules.kt", splitFiles)
        // The pure face says PocketMove?, the engine face narrows to DotaPocketMove?. Kotlin's static
        // type at the call site is the PURE one, and the chained read resolves against it — then
        // walks down to DotaPocketMove's binding exactly as the receiver did.
        assertContains(
            lua,
            "GetAbilityName()",
            message = "the chained read must reach the bound engine accessor:\n$lua",
        )
        assertFalse(lua.contains(":getMoveId()"), "the pure member's own name reaches nothing:\n$lua")
    }

    @Test
    fun `the pure interface emits nothing and names no engine method`() {
        val lua = transpile("PocketUnit.kt", splitFiles)
        assertFalse(lua.contains("PocketUnit = {}"), "a suppressed interface emits no table:\n$lua")
        assertFalse(lua.contains("PocketMove = {}"), "a suppressed interface emits no table:\n$lua")
        for (engineName in listOf("IsAlive", "GetEntityIndex", "GetAbilityByIndex", "FindAbilityByName")) {
            assertFalse(
                lua.contains(engineName),
                "the pure file must name no engine method — it named $engineName:\n$lua",
            )
        }
    }

    @Test
    fun `two sub-interfaces binding one member differently are rejected loudly`() {
        val error =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    "Rules.kt",
                    mapOf(
                        "Pure.kt" to
                            """
                            package game

                            @com.isycat.ktox.annotations.NativeName("Handle")
                            interface Handle {
                                val alive: Boolean
                            }
                            """,
                        "Engines.kt" to
                            """
                            package game

                            import com.isycat.ktox.annotations.NativeName
                            import com.isycat.ktox.annotations.externalSource

                            @NativeName("Handle")
                            interface DotaHandle : Handle {
                                @NativeName("IsAlive")
                                override val alive: Boolean get() = externalSource()
                            }

                            @NativeName("Handle")
                            interface OtherHandle : Handle {
                                @NativeName("IsNotDead")
                                override val alive: Boolean get() = externalSource()
                            }
                            """,
                        "Rules.kt" to
                            """
                            package game

                            object Rules {
                                fun alive(h: Handle): Boolean = h.alive
                            }
                            """,
                    ),
                )
            }
        val message = error.message ?: ""
        assertContains(message, "Handle.alive", message = "the rejection must name the member: $message")
        assertContains(message, "IsAlive", message = "the rejection must name both bindings: $message")
        assertContains(message, "IsNotDead", message = "the rejection must name both bindings: $message")
        assertContains(message, "DotaHandle", message = "the rejection must name the owners: $message")
        assertContains(message, "OtherHandle", message = "the rejection must name the owners: $message")
    }

    /**
     * The whole point, executed: a bare handle carrying ONLY the engine's own methods, called
     * through a `PocketUnit`-typed parameter.
     */
    @Test
    fun `a bare engine handle answers every pure-face call`() {
        val lua = transpile("Rules.kt", splitFiles)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(
            lua
                .lineSequence()
                .filterNot { it.startsWith("require(") || it.startsWith("ktox_require(") }
                .joinToString("\n"),
            "Rules.lua",
        ).call()
        globals.load(
            """
            local thunder = {}
            function thunder:GetAbilityName() return "thunder" end

            handle = {}
            function handle:IsAlive() return true end
            function handle:GetEntityIndex() return 42 end
            function handle:FindAbilityByName(name) return name == "thunder" and thunder or nil end
            function handle:GetAbilityByIndex(i) return i == 0 and thunder or nil end

            aliveResult = Rules.alive(handle)
            idResult = Rules.id(handle)
            byNameIsThunder = Rules.byName(handle) == thunder
            byIndexIsThunder = Rules.byIndex(handle) == thunder
            firstId = Rules.firstMoveId(handle)
            """.trimIndent(),
            "Probe.lua",
        ).call()

        assertTrue(globals.get("aliveResult").toboolean(), "u.alive must run IsAlive on the handle")
        assertEquals(42, globals.get("idResult").toint(), "u.id must run GetEntityIndex on the handle")
        assertTrue(globals.get("byNameIsThunder").toboolean(), "the String overload must run FindAbilityByName")
        assertTrue(globals.get("byIndexIsThunder").toboolean(), "the Int overload must run GetAbilityByIndex")
        assertEquals(
            "thunder",
            globals.get("firstId").tojstring(),
            "the chained read must run GetAbilityName on the narrowed result",
        )
    }
}
