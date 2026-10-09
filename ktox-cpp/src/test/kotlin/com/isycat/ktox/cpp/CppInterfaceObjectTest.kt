package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * The pure-data interface + object-literal pair, EXECUTED. The golden pin
 * (`Opts{ .count = 7 }`) only asserted the expression TEXT: the interface emission put a virtual
 * destructor on every interface, which makes the class a NON-AGGREGATE — so the only construction
 * an interface has was a compile error three files from its cause, on every consumer with a C++
 * gate, and invisible here without executing.
 */
@RunWith(CppProbeBatch::class)
class CppInterfaceObjectTest {
    @Test
    fun `a pure-data interface constructs through its designated initialiser`() {
        CppExecutionHarness.assertProbe(
            """
                interface Opts {
                    var count: Int
                    var label: String
                }

                fun make(): Opts = object : Opts {
                    override var count = 7
                    override var label = "up"
                }

                fun probe(): String {
                    val opts = make()
                    return "${'$'}{opts.count}/${'$'}{opts.label}"
                }
            """,
            "7/up",
        )
    }

    @Test
    fun `mutation through an aggregate-typed parameter is visible to the caller`() {
        // The aggregate is a REFERENCE like every object: `interface Opts { var count }` passed
        // to a mutating function is the same visibility contract as a class — the value model
        // mutated a copy and answered the old value with exit 0.
        CppExecutionHarness.assertProbe(
            """
                interface Opts {
                    var count: Int
                }

                fun raise(o: Opts) {
                    o.count = o.count + 5
                }

                fun probe(): Int {
                    val opts = object : Opts {
                        override var count = 1
                    }
                    raise(opts)
                    raise(opts)
                    return opts.count
                }
            """,
            "11",
        )
    }

    @Test
    fun `aggregate equality is identity - kotlin interfaces carry no equals`() {
        CppExecutionHarness.assertProbe(
            """
                interface Opts {
                    var count: Int
                }

                fun probe(): String {
                    val a = object : Opts { override var count = 1 }
                    val b = object : Opts { override var count = 1 }
                    val c = a
                    return "${'$'}{a == b},${'$'}{a == c},${'$'}{a === c}"
                }
            """,
            "false,true,true",
        )
    }
}
