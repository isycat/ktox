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
 * A SAME-PACKAGE dependency is a dependency, and owes a require.
 *
 * Kotlin needs no import to reach another file in its own package, so the require scan cannot read
 * the import list alone — it matches the file's REFERENCES against the declarations it could be
 * using. Two things fell out of that match and took the require with them:
 *
 *  - a read renamed onto an extension's free face (`m.moveId` → `PocketMove_moveId(m)`) no longer
 *    carried the name the scan matches on, so the file that DEFINES that function was never
 *    required;
 *  - a SUPERTYPE names its base nowhere else, so a same-package base was never required either.
 *
 * The module then loaded without the module it calls into. Any load order that happened to pull the
 * other file in first worked, which is why it survived to a sim harness that requires one module —
 * `PocketMove_moveId` was nil and every move reading its own entry died on `attempt to call nil`.
 */
class LuaSamePackageRequireTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-same-package-require").toFile()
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

    /** Two files, one package, NO imports between them. */
    private val samePackageFiles =
        mapOf(
            "MoveFamilies.kt" to
                """
                package moves

                @com.isycat.ktox.annotations.NativeName("PocketMove")
                interface PocketMove

                val PocketMove.moveId: String get() = "move"

                fun defaultPower(): Int = 40

                open class OutOfReachMove {
                    open fun reach(): Int = 7
                }
                """,
            "Moves.kt" to
                """
                package moves

                class Beatup : OutOfReachMove() {
                    override fun reach(): Int = 9
                }

                object Rules {
                    fun idOf(m: PocketMove): String = m.moveId

                    fun power(): Int = defaultPower()
                }
                """,
        )

    @Test
    fun `a same-package extension, function and supertype all owe a require`() {
        val lua = transpile("Moves.kt", samePackageFiles)
        assertContains(
            lua,
            "ktox_require(\"MoveFamilies\")",
            message = "the file that DEFINES what this one calls has to load first:\n$lua",
        )
        assertContains(lua, "PocketMove_moveId(m)", message = "the extension read takes the free face:\n$lua")
    }

    @Test
    fun `an imported dependency still emits its require`() {
        val lua =
            transpile(
                "Caller.kt",
                mapOf(
                    "Lib.kt" to
                        """
                        package lib

                        fun helper(): Int = 3
                        """,
                    "Caller.kt" to
                        """
                        package app

                        import lib.helper

                        object Rules {
                            fun go(): Int = helper()
                        }
                        """,
                ),
            )
        assertContains(lua, "ktox_require(\"Lib\")", message = "the import-driven case stays green:\n$lua")
    }

    /** The shape that actually broke: load ONLY the dependent module and call into it. */
    @Test
    fun `loading only the dependent module still answers`() {
        val dependent = transpile("Moves.kt", samePackageFiles)
        val dependency = transpile("MoveFamilies.kt", samePackageFiles)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()

        // Stand in for the module loader: `ktox_require` resolves the ONE require the dependent
        // module emits. If it emitted none, `PocketMove_moveId` is simply never defined.
        globals.load(
            """
            __loaded = {}
            function ktox_require(path)
                if __loaded[path] then return end
                __loaded[path] = true
                if path == "MoveFamilies" then __load_dependency() end
            end
            """.trimIndent(),
            "loader.lua",
        ).call()
        globals.set(
            "__load_dependency",
            object : org.luaj.vm2.lib.ZeroArgFunction() {
                override fun call(): org.luaj.vm2.LuaValue {
                    globals.load(
                        dependency.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"),
                        "MoveFamilies.lua",
                    ).call()
                    return org.luaj.vm2.LuaValue.NIL
                }
            },
        )
        globals.load(
            dependent.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"),
            "Moves.lua",
        ).call()
        globals.load("answer = Rules.idOf({})", "probe.lua").call()

        assertEquals(
            "move",
            globals.get("answer").tojstring(),
            "the dependent module must pull in the one that defines the function it calls",
        )
    }
}
