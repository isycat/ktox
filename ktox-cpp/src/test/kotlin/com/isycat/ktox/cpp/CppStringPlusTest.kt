package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's `String.plus(Any?)` EXECUTED: the right operand joins as its string, whatever its type. C++ added an Int
 * or a Char to the literal's pointer (`"v=" + 3` answered ""), `+=` appended the character with that code, and two
 * literals did not compile.
 */
@RunWith(CppProbeBatch::class)
class CppStringPlusTest {
    @Test
    fun `a string plus any value joins the value's string`() {
        CppExecutionHarness.assertProbe(
            """
                fun probe(): String {
                    val n = 3
                    val c = 'x'
                    val d: Int? = null
                    var s = "s"
                    s += 5
                    s += 'y'
                    val parts = listOf("v=" + n, "c=" + c, "a" + "b", "d=" + d, s, "t=" + true)
                    return parts.joinToString("|")
                }
            """,
            "v=3|c=x|ab|d=null|s5y|t=true",
        )
    }
}
