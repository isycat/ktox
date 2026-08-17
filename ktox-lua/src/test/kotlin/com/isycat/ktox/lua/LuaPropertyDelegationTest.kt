package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Property delegation (`by`) beyond `lazy`: custom source-declared delegates and map-backed
 * properties WORK; everything the lowering cannot do faithfully fails the BUILD.
 *
 * EXECUTED, because every defect here was silent: the delegate expression was discarded, the
 * property emitted as a plain nil field, and `getValue`/`setValue` never ran.
 */
class LuaPropertyDelegationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-property-delegation").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(source: String): String {
        val lua = transpile(source)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a custom delegate routes member and top-level reads through getValue`() {
        assertEquals(
            "real:tag/top:topTag",
            probe(
                """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "${'$'}v:${'$'}{property.name}"
                }

                class Tagged {
                    val tag: String by Const("real")
                }

                val topTag: String by Const("top")

                fun probe(): String = Tagged().tag + "/" + topTag
                """,
            ),
        )
    }

    @Test
    fun `a delegated var write runs setValue`() {
        assertEquals(
            "init/set:x",
            probe(
                """
                import kotlin.reflect.KProperty

                class Box {
                    var stored: String = "init"

                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = stored

                    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
                        stored = "set:${'$'}value"
                    }
                }

                class Mutable {
                    val box = Box()
                    var slot: String by box
                }

                fun probe(): String {
                    val m = Mutable()
                    val before = m.slot
                    m.slot = "x"
                    return before + "/" + m.slot
                }
                """,
            ),
        )
    }

    @Test
    fun `a map-backed property reads the value and a miss raises`() {
        assertEquals(
            "m/THREW",
            probe(
                """
                class Mapped(private val src: Map<String, String>) {
                    val mapped: String by src
                }

                class Missing(private val src: Map<String, String>) {
                    val absent: String by src
                }

                fun probe(): String {
                    val hit = Mapped(mapOf("mapped" to "m")).mapped
                    var missed = "?"
                    try {
                        missed = Missing(mapOf("other" to "x")).absent
                    } catch (e: Exception) {
                        missed = "THREW"
                    }
                    return hit + "/" + missed
                }
                """,
            ),
        )
    }

    @Test
    fun `lateinit stays a plain nil field with no accessor routing`() {
        // Pins the RECORDED decision: lateinit reads answer nil where Kotlin throws — the
        // hasDelegate() routing must not capture it.
        assertEquals(
            "nil",
            probe(
                """
                class Late {
                    lateinit var name: String
                }

                fun probe(): String {
                    val n: String? = Late().name
                    return if (n == null) "nil" else n
                }
                """,
            ),
        )
    }

    @Test
    fun `a non-delegate KProperty parameter is left untouched`() {
        // Guards the retype's SCOPE: only delegate operators are lowered — a plain function
        // keeps its parameter and its member read exactly as written.
        val lua =
            transpile(
                """
                import kotlin.reflect.KProperty

                fun log(p: KProperty<*>): String = p.name
                """,
            )
        assertContains(lua, "p.name", message = "a non-operator KProperty param must not be retyped:\n$lua")
    }

    @Test
    fun `a delegated local is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.reflect.KProperty

                    class Const(private val v: String) {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                    }

                    fun probe(): String {
                        val v: String by Const("loc")
                        return v
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "LOCAL")
    }

    @Test
    fun `Delegates observable is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates

                    class Observed {
                        var log = ""
                        var watched: String by Delegates.observable("init") { _, old, new -> log = old + ">" + new }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "kotlin.properties.Delegates")
        assertContains(failure.message ?: "", "setter body")
    }

    @Test
    fun `a KProperty member other than name is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.reflect.KProperty

                    class Reflective {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String =
                            property.returnType.toString()
                    }

                    class User {
                        val x: String by Reflective()
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "returnType")
    }

    @Test
    fun `a compiled classpath delegate is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    val seeded: String by lazyOf("x")

                    fun probe(): String = seeded
                    """,
                )
            }
        assertContains(failure.message ?: "", "compiled code")
    }

    @Test
    fun `an unresolvable delegate is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    class User {
                        val x: String by Unknown()
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "cannot lower `by`")
    }
}
