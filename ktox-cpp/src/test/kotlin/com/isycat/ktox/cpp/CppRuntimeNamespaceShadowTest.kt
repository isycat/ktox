package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Kotlin local named `std` or `ktox`, EXECUTED under zig c++.
 *
 * C++ has no globals to shadow, but a NAMESPACE name is looked up like any other name: a local `std` hides the
 * namespace, and every `std::string` the emitter wrote around it stops naming a type ("'std' is not a class,
 * namespace, or enumeration"). The emitted code qualifies with `std::` and `ktox::` throughout the user's own scope,
 * so both are names a local cannot carry.
 *
 * Core renames such a local for every target ([com.isycat.ktox.core.KotlinMetadata.RESERVED_LOCAL_NAMES]); which
 * names those are is held to what the emitters write by TargetRuntimeGlobalsAreReservedTest.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppRuntimeNamespaceShadowTest {
    private fun shadowed(): String {
        val std = "s"
        val ktox = listOf("a", "b")
        val joined = ktox.joinToString("-")
        return std + "," + joined + "," + ktox.size
    }

    private fun shadowedParameter(std: Int): String {
        val ktox = "k$std"
        return ktox + "," + ktox.length
    }

    @Test
    fun `locals named after the namespaces the emitted code qualifies with`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val std = "s"
                val ktox = listOf("a", "b")
                val joined = ktox.joinToString("-")
                return std + "," + joined + "," + ktox.size
            }
            """,
            shadowed(),
        )
    }

    @Test
    fun `a parameter named std`() {
        CppExecutionHarness.assertProbe(
            """
            fun shadowedParameter(std: Int): String {
                val ktox = "k${'$'}std"
                return ktox + "," + ktox.length
            }

            fun probe(): String = shadowedParameter(3)
            """,
            shadowedParameter(3),
        )
    }
}
