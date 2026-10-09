package com.isycat.ktox.cpp

import java.io.File
import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * EXECUTED contract for behavior-carrying object literals: `object : Iface { override … }` over
 * a reference-model supertype emits a function-local derived struct handed out as
 * `shared_ptr<Iface>` — the override must dispatch through the interface, because the OLD
 * emission silently dropped the method (or refused the file). A literal reading an enclosing
 * local or parameter carries it as a member (core's OBJECT_LITERAL_CAPTURES).
 */
@RunWith(CppProbeBatch::class)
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
    fun `a literal that reads an enclosing local carries it`() {
        // The literal used to be refused for reading `salutation`: the local struct had nothing to capture with.
        // Core stamps what it reads (OBJECT_LITERAL_CAPTURES); the struct takes it as a member.
        CppExecutionHarness.assertProbe(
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
            fun probe(): String = make().greet()
            """,
            "yo",
        )
    }
}
