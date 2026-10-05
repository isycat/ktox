package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * A check against a class the RUNTIME defines - a library class whose class-level `@NativeName` names it, the way
 * dota-lua-types declares the engine's (`BaseNPC` is the engine's `CDOTA_BaseNPC`) - asks the runtime's class of that
 * name. The prelude binds the fixture classes ([lua.HostEntity], [lua.HostUnit]) the way dota's engine binds its own: a
 * global table per class, reading through its metatable's `__index` to its base's, and one metatable per class that
 * every instance shares, whose `__index` is the class - the chain dota's `HasBaseClass` walks.
 *
 * Checked by the Kotlin name, nothing was bound to it: `unit is BaseNPC` was false for every unit (pocket2's
 * UnitBodies), `as? BaseNPC` passed every value through (roshandatingsim's entity handlers), and
 * `filterIsInstance<BaseNPC>()` refused at run time for a class it could not find.
 */
class NativeClassCheckTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-native-class").toFile()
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
        call: String,
    ): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        LuaTestRuntime.installRequire(globals)
        globals.load(PRELUDE, "host.lua").call()
        globals.load(lua, "Test.lua").call()
        return globals.load("return $call", "call.lua").call().tojstring()
    }

    @Test
    fun `is, as and filterIsInstance against a runtime class ask the runtime's class of its name`() {
        val lua =
            transpileSource(
                """
                import lua.HostEntity
                import lua.HostUnit

                fun kind(v: Any?): String =
                    when (v) {
                        is HostUnit -> "unit " + v.name()
                        is HostEntity -> "entity " + v.name()
                        else -> "other"
                    }

                fun probe(unit: Any?, entity: Any?, plain: Any?, nothing: Any?): String {
                    val checks =
                        listOf(unit is HostUnit, unit is HostEntity, entity is HostUnit, entity !is HostUnit, plain is HostEntity, nothing is HostEntity)
                    val casts =
                        listOf(unit as? HostUnit, entity as? HostUnit, entity as? HostEntity, plain as? HostEntity, nothing as? HostEntity)
                            .map { it?.name() ?: "-" }
                    val found = listOf(unit, entity, plain, nothing).filterIsInstance<HostEntity>().map { it.name() }
                    return "${'$'}checks ${'$'}casts ${'$'}{kind(unit)} / ${'$'}{kind(entity)} / ${'$'}{kind(plain)} ${'$'}found"
                }
                """,
            )
        assertContains(lua, "ktox_isNative(unit, \"CHost_Unit\")")
        assertContains(lua, "ktox_asNative(entity, \"CHost_Unit\")")
        assertEquals(
            "[true, true, false, true, false, false] [axe, -, tree, -, -] unit axe / entity tree / other [axe, tree]",
            run(lua, "probe(makeUnit(), makeEntity(), {}, nil)"),
            lua,
        )
    }

    @Test
    fun `an event payload is a plain record, which no runtime class is asked about`() {
        // A data class's values are literals, and its class-level name is the event's: `is` answers false and `as?` the
        // value, as both always did (docs/known-limitations.md, `as?` on an extern class).
        val lua =
            transpileSource(
                """
                import lua.HostSpawned

                fun probe(plain: Any?): String = "" + (plain is HostSpawned) + " " + ((plain as? HostSpawned) != null)
                """,
            )
        assertEquals("false true", run(lua, "probe({ id = 1 })"), lua)
    }

    private companion object {
        val PRELUDE =
            """
            CHost_Entity = { GetName = function(self) return self.label end }
            CHost_Unit = setmetatable({}, { __index = CHost_Entity })
            local entityInstance = { __index = CHost_Entity }
            local unitInstance = { __index = CHost_Unit }
            function makeEntity() return setmetatable({ label = "tree" }, entityInstance) end
            function makeUnit() return setmetatable({ label = "axe" }, unitInstance) end
            """.trimIndent()
    }
}
