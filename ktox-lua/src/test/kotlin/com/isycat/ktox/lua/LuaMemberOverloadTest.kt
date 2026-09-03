package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * MEMBER same-name overloads disambiguated by @NativeName, and bare member calls inside
 * lambdas nested in init blocks — the pair an instance-scoped authoring DSL stands on
 * (abstract base with collector methods; content subclasses author in init).
 */
class LuaMemberOverloadTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-member-overload").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `member overloads route by NativeName and bare calls in init lambdas bind the instance`() {
        val file = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import com.isycat.ktox.annotations.NativeName

                class Spec(val n: Int)

                abstract class ModuleBase {
                    val seen = mutableListOf<String>()

                    fun objective(id: String, kind: String, target: Int = 1) {
                        seen.add(id + kind + target)
                    }

                    @NativeName("objective_spec")
                    fun objective(spec: Spec) {
                        seen.add("s" + spec.n)
                    }

                    @NativeName("objective_id_spec")
                    fun objective(id: String, spec: Spec) {
                        seen.add(id + spec.n)
                    }

                    fun quest(content: () -> Unit) {
                        content()
                    }

                    fun mk(n: Int): Spec = Spec(n)
                }

                class Chapter : ModuleBase() {
                    init {
                        quest {
                            objective("a", "k")
                            objective(mk(2))
                            objective("b", mk(3))
                        }
                    }
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file)).lines()
            .joinToString("\n") { it.trim() }
        assertTrue("function ModuleBase:objective_spec(" in lua, "spec member must DECLARE under its native name:\n$lua")
        assertTrue("function ModuleBase:objective_id_spec(" in lua, "id+spec member must DECLARE under its native name:\n$lua")
        assertTrue("self:objective_spec(self:mk(2))" in lua, "bare spec call in init lambda must route via self:\n$lua")
        assertTrue("self:objective_id_spec(\"b\", self:mk(3))" in lua, "id+spec call must route via self:\n$lua")
        assertTrue("self:objective(\"a\", \"k\", nil)" in lua, "plain member call keeps its name via self:\n$lua")
    }

    @Test
    fun `bare operator-invoke of a member property invokes the field's value`() {
        val file = File(tempDir, "Test.kt").apply {
            writeText(
                """
                class Handle {
                    operator fun invoke(a: Int = 0, content: (() -> Unit)? = null): Handle = this
                }

                abstract class Base {
                    fun quest(content: () -> Unit) {
                        content()
                    }

                    fun mk(): Handle = Handle()
                }

                class Chapter : Base() {
                    val h = mk()

                    init {
                        quest {
                            h { }
                        }
                    }
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file)).lines()
            .joinToString("\n") { it.trim() }
        assertTrue("self.h:invoke(nil, function" in lua, "bare property invoke reads the FIELD and invokes its value:\n" + lua)
        assertTrue("\nh(" !in lua, "no bare global call may remain:\n" + lua)
    }
}
