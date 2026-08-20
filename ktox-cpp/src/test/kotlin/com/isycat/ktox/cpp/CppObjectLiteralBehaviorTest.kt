package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * EXECUTED contract for behavior-carrying object literals: `object : Iface { override … }` over
 * a reference-model supertype emits a function-local derived struct handed out as
 * `shared_ptr<Iface>` — the override must dispatch through the interface, because the OLD
 * emission silently dropped the method (or refused the file). The soundness boundary stays
 * loud: a literal capturing an enclosing local/parameter is still rejected.
 */
class CppObjectLiteralBehaviorTest {
    @Test
    fun `a literal's override dispatches through the interface reference`() {
        CppExecutionHarness.assertProbe(
            """
            interface Greeter {
                fun greet(): String
            }
            fun deliver(g: Greeter): String = g.greet()
            fun probe(): String {
                val g = object : Greeter {
                    override fun greet(): String = "hi"
                }
                return deliver(g) + "/" + g.greet()
            }
            """,
            "hi/hi",
        )
    }

    @Test
    fun `a literal over an open class overrides and reaches the base's state`() {
        CppExecutionHarness.assertProbe(
            """
            open class Counter(var count: Int) {
                open fun step(): Int {
                    count = count + 1
                    return count
                }
            }
            fun run(c: Counter): Int {
                c.step()
                c.step()
                return c.count
            }
            fun probe(): Int {
                val doubling = object : Counter(0) {
                    override fun step(): Int {
                        count = count + 2
                        return count
                    }
                }
                return run(doubling)
            }
            """,
            "4",
        )
    }

    @Test
    fun `a literal with its own property serves it through the override`() {
        CppExecutionHarness.assertProbe(
            """
            interface Tagger {
                fun tag(): String
            }
            fun probe(): String {
                val t = object : Tagger {
                    val prefix: String = "id-"
                    override fun tag(): String = prefix + "7"
                }
                return t.tag()
            }
            """,
            "id-7",
        )
    }

    @Test
    fun `a capturing literal still throws the unsupported rejection`() {
        val tempDir = Files.createTempDirectory("ktox-cpp-obj-capture").toFile()
        try {
            val transpiler = KotlinToCppTranspiler()
            try {
                val kt =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            interface Greeter {
                                fun greet(): String
                            }
                            fun make(): Greeter {
                                val salutation = "yo"
                                return object : Greeter {
                                    override fun greet(): String = salutation
                                }
                            }
                            """.trimIndent(),
                        )
                    }
                val e =
                    assertFailsWith<KtoxUnsupportedException> {
                        transpiler.transpile(kt, allSourceFiles = listOf(kt))
                    }
                assertContains(e.message ?: "", "CAPTURES")
                assertContains(e.message ?: "", "salutation")
            } finally {
                transpiler.close()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
