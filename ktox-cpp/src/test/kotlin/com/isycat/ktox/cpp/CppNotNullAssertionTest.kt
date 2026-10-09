package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `x!!` on null throws NullPointerException, so a clause naming it takes the failure — a nullable String (a
 * std::optional here) and a nullable object (a std::shared_ptr) alike. EXECUTED under zig c++; the expected value is
 * the same Kotlin in this JVM. Twins: LuaNotNullAssertionTest, JsNotNullAssertionTest.
 */
@RunWith(CppProbeBatch::class)
class CppNotNullAssertionTest {
    private object Mirror {
        class Box(
            val n: Int,
        )

        fun find(k: Int): Box? = if (k > 0) Box(k) else null

        fun label(s: String?): String =
            try {
                s!!.length.toString()
            } catch (e: NullPointerException) {
                "npe"
            } catch (e: Exception) {
                "other"
            }

        fun count(k: Int): String =
            try {
                find(k)!!.n.toString()
            } catch (e: NullPointerException) {
                "npe"
            }

        fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
    }

    @Test
    fun `a failed non-null assertion is a NullPointerException`() {
        CppExecutionHarness.assertProbe(
            """
            class Box(val n: Int)

            fun find(k: Int): Box? = if (k > 0) Box(k) else null

            fun label(s: String?): String =
                try {
                    s!!.length.toString()
                } catch (e: NullPointerException) {
                    "npe"
                } catch (e: Exception) {
                    "other"
                }

            fun count(k: Int): String =
                try {
                    find(k)!!.n.toString()
                } catch (e: NullPointerException) {
                    "npe"
                }

            fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
            """.trimIndent() + "\n",
            Mirror.probe(),
        )
    }
}
