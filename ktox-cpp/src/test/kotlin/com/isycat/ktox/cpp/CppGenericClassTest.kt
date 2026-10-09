package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A generic class constructed without spelling its type argument, EXECUTED under zig c++. `Box(99)` emitted
 * `std::make_shared<Box>(99)` — a template named with no argument at all, which does not compile — because the
 * emission spells only the type arguments the SOURCE spells, and Kotlin infers this one from the constructor
 * argument. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppGenericClassTest {
    @Test
    fun `a generic class takes the type argument Kotlin inferred`() {
        CppExecutionHarness.assertProbe(
            """
            class Box<T>(
                val value: T,
            ) {
                fun get(): T = value
            }

            class Pairing<A, B>(
                val first: A,
                val second: B,
            ) {
                fun describe(): String = "" + first + ":" + second
            }

            fun probe(): String {
                val intBox = Box(99)
                val strBox = Box("hello")
                val spelled = Box<Int>(7)
                val pairing = Pairing(1, "one")
                return "" + intBox.get() + "|" + strBox.get() + "|" + spelled.get() + "|" + pairing.describe()
            }
            """,
            "99|hello|7|1:one",
        )
    }
}
