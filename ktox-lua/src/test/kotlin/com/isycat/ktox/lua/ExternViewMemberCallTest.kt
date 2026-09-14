package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * An EXTENSION BINDING — `@NativeName("GetHealth") fun DotaUnit.engineHealth(): Int = externalSource()`
 * — is the engine's own method under the engine's name: it declares no body, so no free function is
 * ever emitted for it, and its call dispatches on the receiver. pocket2 binds its engine getters this
 * way over `interface DotaPocketUnit : BaseNPCCreature, PocketUnit`. Renamed onto the free face the
 * extension WOULD have had (`DotaUnit_GetHealth(unit)`), every engine read reached a global nobody
 * defines and answered "attempt to call nil".
 */
class ExternViewMemberCallTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-extern-view-member").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    private fun run(
        lua: String,
        handle: String,
    ): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "@Test.lua").call()
        globals.load("handle = $handle", "@handle.lua").call()
        return globals.get("probe").call(globals.get("handle")).tojstring()
    }

    @Test
    fun `an extension binding dispatches on its receiver under the engine's name`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                interface PureUnit

                interface DotaUnit :
                    BaseNPC,
                    PureUnit

                val PureUnit.dota: DotaUnit get() = this as DotaUnit

                val PureUnit.hp: Int get() = this.dota.engineHealth()

                val PureUnit?.standing: Boolean
                    get() {
                        val unit: PureUnit = this ?: return false
                        return unit.dota.engineHealth() > 0 && unit.dota.engineAlive()
                    }

                var PureUnit.tier: Int
                    get() = this.dota.engineTier()
                    set(value) {
                        this.dota.engineSetTier(value)
                    }

                fun PureUnit.mend(amount: Int) {
                    this.dota.engineMend(amount, null)
                }

                fun PureUnit?.maybeAlive(): Boolean? = this?.dota?.engineAlive()

                fun PureUnit.isWounded(): Boolean = this.dota.engineHealth() < 2

                fun PureUnit?.unhurt(): Boolean = this?.isWounded() == false

                @NativeName("GetHealth")
                private fun DotaUnit.engineHealth(): Int = externalSource()

                @NativeName("IsAlive")
                private fun DotaUnit.engineAlive(): Boolean = externalSource()

                @NativeName("GetTier")
                private fun DotaUnit.engineTier(): Int = externalSource()

                @NativeName("SetTier")
                private fun DotaUnit.engineSetTier(value: Int): Unit = externalSource()

                @NativeName("Mend")
                private fun DotaUnit.engineMend(
                    amount: Int,
                    source: Any?,
                ): Unit = externalSource()

                fun probe(unit: PureUnit): String {
                    unit.mend(3)
                    unit.tier = unit.tier + 1
                    return "" + unit.hp + ":" + unit.standing + ":" + unit.tier + ":" + unit.maybeAlive() + ":" + unit.unhurt()
                }
                """,
            )
        for (face in listOf(":GetHealth()", ":IsAlive()", ":GetTier()", ":SetTier(", ":Mend(")) {
            assertContains(lua, face, message = "the engine's own method `$face`:\n$lua")
        }
        assertFalse(lua.contains("DotaUnit_"), "a binding has no free face to call:\n$lua")
        val handle =
            """
            setmetatable({ hp = 4, tier = 1 }, { __index = {
                GetHealth = function(self) return self.hp end,
                IsAlive = function() return true end,
                GetTier = function(self) return self.tier end,
                SetTier = function(self, v) self.tier = v end,
                Mend = function(self, amount, source) self.hp = self.hp + amount end,
            } })
            """
        assertEquals("7:true:2:true:true", run(lua, handle), lua)
    }

    /**
     * A MEMBER beats a same-named extension. On `DotaUnit : BaseNPC, PureUnit`, Kotlin resolves
     * `this.dota.health` to BaseNPC's `health` and `this.dota.removeSelf()` to BaseNPC's `removeSelf`,
     * never to the `PureUnit` extensions of the same names they sit in. Resolved to the extension
     * instead, the getter called itself forever (`return PureUnit_health(PureUnit_dota(self))`) and the
     * write became a plain field assignment. pocket2 worked around it with private `engine*()` bindings.
     */
    @Test
    fun `a member wins over a same-named extension on a source interface extending an extern`() {
        val lua =
            transpileSource(
                """
                interface PureUnit

                interface DotaUnit :
                    BaseNPC,
                    PureUnit

                val PureUnit.dota: DotaUnit get() = this as DotaUnit

                val PureUnit.health: Int get() = this.dota.health

                fun PureUnit.heal(amount: Int) {
                    this.dota.health = this.dota.health + amount
                }

                fun PureUnit.removeSelf() {
                    this.dota.removeSelf()
                }

                fun probe(unit: PureUnit): String {
                    unit.heal(3)
                    unit.removeSelf()
                    return "" + unit.health
                }
                """,
            )
        for (face in listOf(":GetHealth()", ":SetHealth(", ":RemoveSelf()")) {
            assertContains(lua, face, message = "the member's engine method `$face`:\n$lua")
        }
        val handle =
            """
            setmetatable({ hp = 4 }, { __index = {
                GetHealth = function(self) return self.hp end,
                SetHealth = function(self, v) self.hp = v end,
                RemoveSelf = function(self) self.hp = self.hp + 100 end,
            } })
            """
        assertEquals("107", run(lua, handle), lua)
    }
}
