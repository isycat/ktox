package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * Kotlin stringification, EXECUTED: a Boolean prints the word and a nullable prints its value or
 * "null". The generic ostream `ktox::toString` printed 1/0 for booleans (silent wrong text) and
 * did not compile at all for `std::optional`.
 */
class CppStringificationTest {
    @Test
    fun `booleans and nullables stringify as Kotlin spells them`() {
        CppExecutionHarness.assertProbe(
            """
                fun probe(): String {
                    val yes = true
                    val no = false
                    val absent: Int? = null
                    val present: Int? = 5
                    return "${'$'}{yes}/${'$'}{no}/${'$'}{absent}/${'$'}{present}"
                }
            """,
            "true/false/null/5",
        )
    }
}
