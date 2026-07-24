package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #44, JAR parity: ktox libraries and typings are Maven-distributed, so
 * every resolution path must work from COMPILED signatures alone. A generic event API
 * (`fun <T> listen(key: EventKey<T>, handler: (T) -> Unit)`) left the handler's lambda param
 * untypeable — value-class member reads on it survived as dangling accesses. The param now
 * types by unifying the callee's generic signature (source text or java generic reflection)
 * against sibling arguments' declared types.
 */
class JarGenericBindingTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-jar-generic-test").toFile()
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

    @Test
    fun `generic JAR event handler lambda param types from the compiled signature`() {
        val lua =
            transpileSource(
                """
                import game.COMPILED_KILLED
                import game.onCompiledEvent

                fun watch(ids: MutableMap<Int, Boolean>) {
                    onCompiledEvent(COMPILED_KILLED, { event ->
                        ids[event.entindex_killed.value] = true
                    }, null)
                }
                """,
            )
        assertTrue(
            !lua.contains("entindex_killed.value"),
            "value-class read on a generic jar event payload must erase .value:\n$lua",
        )
    }

    @Test
    fun `generic SOURCE event handler lambda param types from the declared signature`() {
        val lua =
            transpileSource(
                """
                import game.CompiledEntityIndex

                class Key3<T>(val name: String)

                class Killed3(val entindex_killed: CompiledEntityIndex)

                val KILLED3: Key3<Killed3> = Key3("killed3")

                fun <T> onEvent3(key: Key3<T>, handler: (event: T) -> Unit) {
                    handler.hashCode()
                }

                fun watch(ids: MutableMap<Int, Boolean>) {
                    onEvent3(KILLED3) { event ->
                        ids[event.entindex_killed.value] = true
                    }
                }
                """,
            )
        assertTrue(
            !lua.contains("entindex_killed.value"),
            "value-class read on a generic source event payload must erase .value:\n$lua",
        )
    }

    @Test
    fun `JAR-declared primitive extension routes to the bundled free function`() {
        // A @KtoxLibrarySource-style jar bundles `string_compiledShout` in its transpiled lua;
        // the consumer's call site must route there, exactly like a source extension.
        val lua =
            transpileSource(
                """
                import game.compiledShout

                fun greet(name: String): String {
                    return name.compiledShout()
                }
                """,
            )
        assertTrue(
            lua.contains("string_compiledShout(name)"),
            "jar extension call must route to the free function:\n$lua",
        )
    }

    @Test
    fun `JAR member function generic collection return carries its element type`() {
        val lua =
            transpileSource(
                """
                import game.CompiledBattle

                fun index(b: CompiledBattle, map: MutableMap<Int, Boolean>) {
                    b.unitIndices().forEach { eid -> map[eid.value] = true }
                }
                """,
            )
        assertTrue(
            !lua.contains("eid.value"),
            "element type of a jar function's List<ValueClass> must resolve:\n$lua",
        )
    }
}
