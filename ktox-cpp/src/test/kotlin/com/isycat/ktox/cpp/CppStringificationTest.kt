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

    @Test
    fun `a simple-name template entry resolves through core like the block form`() {
        // `"$cached"` emitted the raw source TEXT where `"${cached}"` resolved — a bare name no
        // declaration carries once the property's read is an accessor call.
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                val cached: Int by lazy {
                    runs += 1
                    7
                }

                fun probe(): String {
                    val warm = cached
                    return "${'$'}warm/${'$'}cached/${'$'}runs"
                }
            """,
            "7/7/1",
        )
    }
}
