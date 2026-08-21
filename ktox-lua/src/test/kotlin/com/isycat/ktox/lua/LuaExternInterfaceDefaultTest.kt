package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A default-bodied member of an EXTERN interface has no runtime home.
 *
 * `@NativeName` on an interface suppresses its definition: the interface is a compile-time VIEW over
 * a handle the engine built, and the handle's class is whatever the engine made it. A member read
 * through that view lowered to `handle:getMoveId()` — a member that exists only on handles whose
 * class ktox itself emitted. In pocket2 most handles were `GenericPocketAbility`, which materializes
 * the default and answered; `transform` was a `PocketAbility` from a separate class tree, and its
 * handle carried nothing. The read answered NIL with no error, the move vanished from every list
 * keyed on it, and the build stayed green — the correctness of the emitted call depended on which
 * concrete class the handle happened to have.
 *
 * The lowering is the free face #86 gave extension properties on native receivers: the default emits
 * as `Interface_member(self, …)` beside the interface and every call site reaches it through the
 * interface NAME, which always exists. The function still dispatches to the handle's own member
 * first, so a class that overrides the default keeps answering its override through the view.
 */
class LuaExternInterfaceDefaultTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-extern-interface-default").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private val externMoveSource =
        """
        import com.isycat.ktox.annotations.NativeName
        import com.isycat.ktox.annotations.externalSource

        @NativeName("CDOTABaseAbility")
        interface BaseAbility {
            @get:NativeName("GetAbilityName")
            val abilityName: String get() = externalSource()

            @get:NativeName("IsFullyCastable")
            val isFullyCastable: Boolean get() = externalSource()
        }

        @NativeName("DotaPocketMove")
        interface DotaPocketMove : BaseAbility {
            val moveId: String get() = this.abilityName

            val isCastable: Boolean get() = this.isFullyCastable

            fun describe(prefix: String): String = prefix + this.moveId
        }

        object Probe {
            fun idOf(a: DotaPocketMove): String = a.moveId

            fun castable(a: DotaPocketMove): Boolean = a.isCastable

            fun described(a: DotaPocketMove): String = a.describe("move ")
        }
        """

    @Test
    fun `a default read through an extern interface never calls a member of the handle`() {
        val lua = transpile(externMoveSource)
        assertFalse(
            lua.contains("a:getMoveId()"),
            "the handle is not guaranteed to carry getMoveId — that read answered nil:\n$lua",
        )
        assertFalse(
            lua.contains("a:getIsCastable()"),
            "the handle is not guaranteed to carry getIsCastable:\n$lua",
        )
        assertFalse(
            lua.contains("a:describe("),
            "the handle is not guaranteed to carry describe:\n$lua",
        )
        assertContains(lua, "DotaPocketMove_getMoveId(a)", message = "the read takes the free face:\n$lua")
        assertContains(lua, "DotaPocketMove_getIsCastable(a)", message = "the read takes the free face:\n$lua")
        assertContains(
            lua,
            "DotaPocketMove_describe(a, \"move \")",
            message = "the CALL face is the same lowering, receiver first:\n$lua",
        )
    }

    @Test
    fun `the extern interface emits its defaults and keeps its engine bindings native`() {
        val lua = transpile(externMoveSource)
        assertContains(lua, "function DotaPocketMove_getMoveId(self)", message = "the default owes a callee:\n$lua")
        assertContains(lua, "function DotaPocketMove_describe(self, prefix)", message = "…and so does the method:\n$lua")
        // An `externalSource()` body is a BINDING, not a default: the engine handle really does
        // carry GetAbilityName, so it must keep lowering to the engine call.
        assertContains(lua, "self:GetAbilityName()", message = "an engine binding stays an engine call:\n$lua")
        assertFalse(
            lua.contains("DotaPocketMove_getAbilityName"),
            "an externalSource() member is not a default and owes no free function:\n$lua",
        )
        // The interface itself still emits no table.
        assertFalse(lua.contains("DotaPocketMove = {}"), "a suppressed interface emits no table:\n$lua")
    }

    @Test
    fun `a default on a PLAIN interface keeps the member face`() {
        val lua =
            transpile(
                """
                interface PocketMove {
                    val moveId: String get() = "unnamed"
                }

                class PlainMove : PocketMove

                object Probe {
                    fun idOf(p: PocketMove): String = p.moveId
                }
                """,
            )
        assertContains(
            lua,
            "p:getMoveId()",
            message = "a non-extern interface has emitted implementors that all carry the member:\n$lua",
        )
        assertFalse(lua.contains("PocketMove_getMoveId("), "no free face is owed here:\n$lua")
    }

    /**
     * An `override` declared on one extern interface must leave an UNRELATED implementor alone.
     *
     * `class Generic : EngineAbility, Move` shares only `Move` with `DotaMove : EngineBase, Move`,
     * so an override added to DotaMove reaches nothing of Generic's — `castAnimation`, inherited
     * from EngineAbility, is still Generic's to override and still emits under the engine name.
     */
    @Test
    fun `an override on one extern interface leaves an unrelated implementor's members alone`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("CBaseEntity")
                interface EngineBase {
                    @get:NativeName("GetName")
                    val engineName: String get() = externalSource()
                }

                @NativeName("CDOTA_Ability_Lua")
                interface EngineAbility : EngineBase {
                    @get:NativeName("GetCastAnimation")
                    val castAnimation: Int get() = externalSource()
                }

                interface Move {
                    val moveId: String get() = "unnamed"
                }

                @NativeName("DotaMove")
                interface DotaMove : EngineBase, Move {
                    override val moveId: String get() = this.engineName
                }

                class Generic : EngineAbility, Move {
                    override val castAnimation: Int get() = 7
                }
                """,
            )
        assertContains(
            lua,
            "function Generic:getCastAnimation()",
            message = "Generic still overrides the member it inherits from EngineAbility:\n$lua",
        )
        assertContains(
            lua,
            "function Generic:getMoveId()",
            message = "Generic still materializes Move's default — DotaMove's override is not its:\n$lua",
        )
        assertContains(
            lua,
            "function DotaMove_getMoveId(self)",
            message = "DotaMove's own override takes the extern free face:\n$lua",
        )
        assertFalse(
            lua.contains("function Generic:getEngineName()"),
            "an engine binding is never materialized onto an implementor:\n$lua",
        )
    }

    /**
     * The whole point, executed: a handle that carries NOTHING but the engine's own accessors still
     * gets Kotlin's answer, and a handle that overrides the default still answers its override.
     */
    @Test
    fun `the default answers on a handle that carries no member, and an override still wins`() {
        val lua = transpile(externMoveSource)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(
            lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"),
            "Test.lua",
        ).call()
        globals.load(
            """
            -- A foreign engine handle: the engine's accessors and NOTHING ktox emitted.
            foreign = {}
            function foreign:GetAbilityName() return "transform" end
            function foreign:IsFullyCastable() return true end

            -- A handle whose class ktox emitted, overriding the default.
            emitted = {}
            function emitted:GetAbilityName() return "beatup" end
            function emitted:IsFullyCastable() return true end
            function emitted:getMoveId() return "overridden" end

            foreignId = Probe.idOf(foreign)
            foreignCastable = Probe.castable(foreign)
            foreignDescribed = Probe.described(foreign)
            emittedId = Probe.idOf(emitted)
            """.trimIndent(),
            "Probe.lua",
        ).call()

        assertEquals("transform", globals.get("foreignId").tojstring(), "the default must answer on a bare handle")
        assertTrue(globals.get("foreignCastable").toboolean(), "the default must answer on a bare handle")
        assertEquals(
            "move transform",
            globals.get("foreignDescribed").tojstring(),
            "a default METHOD must answer on a bare handle too",
        )
        assertEquals(
            "overridden",
            globals.get("emittedId").tojstring(),
            "a handle that carries the member keeps answering it — the free face dispatches first",
        )
    }
}
