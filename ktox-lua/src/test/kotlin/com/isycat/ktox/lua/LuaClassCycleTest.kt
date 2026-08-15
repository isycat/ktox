package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import org.luaj.vm2.LuaError
import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #259: under a tolerated require cycle a subclass declaration can run while
 * its base's module is half-loaded — the base global still nil — and the emitted
 * `{__index = Base}` froze that nil in FOREVER. Every member inherited across the file boundary
 * then resolved to nil silently, which is the cardinal sin: pocket2's side conditions lost their
 * abstract base's defaults and the field tick crashed on a nil method four calls later.
 *
 * The runtime promises "symbols resolve through globals at call time" for cycles
 * (see ktox_require); ktox_extends makes the class link honour that promise — the base is
 * re-resolved BY NAME on the first inherited lookup and the link heals in place. A base that is
 * genuinely missing still fails LOUD at the lookup, never silently nil.
 */
class LuaClassCycleTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-class-cycle-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private val baseSource =
        """
        open class Animal(val name: String) {
            open fun greet(): String = "generic " + name

            fun kind(): String = "animal"
        }
        """

    private val subSource =
        """
        class Dog(name: String) : Animal(name) {
            override fun greet(): String = "woof " + name
        }
        """

    /** Transpiles both files and returns (baseLua, subLua) with require/sourcemap lines dropped. */
    private fun transpiled(): Pair<String, String> {
        val files =
            mapOf("Animal.kt" to baseSource, "Dog.kt" to subSource)
                .mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
        val symbolIndex = transpiler.buildSymbolIndex(files.values, sourceDirs = listOf(tempDir))
        fun emit(name: String): String =
            transpiler
                .transpile(files.getValue(name), symbolIndex = symbolIndex, allSourceFiles = files.values)
                .lineSequence()
                .filterNot {
                    it.startsWith("require(") || it.startsWith("ktox_require(") ||
                        it.startsWith("ktox_sourcemap_traceback(")
                }.joinToString("\n")
        return emit("Animal.kt") to emit("Dog.kt")
    }

    private fun bootedGlobals(): Globals {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "/ktox-lib.lua not on classpath" }.readText()
        globals.load(lib, "ktox-lib.lua").call()
        return globals
    }

    @Test
    fun `a subclass declared while its base module is half-loaded still inherits`() {
        val (baseLua, subLua) = transpiled()
        val globals = bootedGlobals()
        // The cycle's shape: the SUBCLASS file executes first, base global still nil.
        globals.load(subLua, "Dog.lua").call()
        globals.load(baseLua, "Animal.lua").call()
        val out =
            globals
                .load(
                    """
                    local d = Dog:new("rex")
                    return d:greet() .. "/" .. d:kind()
                    """,
                    "probe.lua",
                ).call()
                .tojstring()
        assertEquals("woof rex/animal", out, "the inherited member must heal through the recorded base name")
    }

    @Test
    fun `an is-check before any inherited lookup also heals the link`() {
        val (baseLua, subLua) = transpiled()
        val globals = bootedGlobals()
        globals.load(subLua, "Dog.lua").call()
        globals.load(baseLua, "Animal.lua").call()
        val out =
            globals
                .load(
                    """
                    local d = Dog:new("rex")
                    return tostring(ktox_isinstance(d, Animal))
                    """,
                    "probe.lua",
                ).call()
                .tojstring()
        assertEquals("true", out, "isinstance must walk an unhealed link by its recorded base name")
    }

    @Test
    fun `a base that never loads fails loud at the first inherited lookup`() {
        val (_, subLua) = transpiled()
        val globals = bootedGlobals()
        globals.load(subLua, "Dog.lua").call()
        val error =
            assertFailsWith<LuaError> {
                // No construction — the base ctor would fail on its own. Indexing an inherited
                // member is the read that used to answer nil; it must NAME the missing base.
                globals.load("""return Dog.kind""", "probe.lua").call()
            }
        assertTrue(
            "Animal" in error.message.orEmpty() && "not loaded" in error.message.orEmpty(),
            "a genuinely missing base must name itself, not resolve to nil: ${error.message}",
        )
    }
}
