package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * The pure-data interface + object-literal pair, EXECUTED. The golden pin
 * (`Opts{ .count = 7 }`) only asserted the expression TEXT: the interface emission put a virtual
 * destructor on every interface, which makes the class a NON-AGGREGATE — so the only construction
 * an interface has was a compile error three files from its cause, on every consumer with a C++
 * gate, and invisible here without executing.
 */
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
}
