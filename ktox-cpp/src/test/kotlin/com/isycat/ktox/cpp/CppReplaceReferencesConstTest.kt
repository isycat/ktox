package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * `@ReplaceReferencesWithLiteral` EXECUTED with its value named by a `const val`, or a template of one, which is all an
 * annotation argument may be; C++ inlines the value as written. Only the argument's first literal piece was read, so a
 * constant replaced nothing and the reference emitted as the bare property it stands in for.
 */
class CppReplaceReferencesConstTest {
    @Test
    fun `a replaced reference inlines the constant its annotation names`() {
        CppExecutionHarness.assertProbe(
            """
                import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
                import com.isycat.ktox.annotations.externalSource

                const val ANSWER = "42"

                @ReplaceReferencesWithLiteral(ANSWER)
                val answer: Int = externalSource()

                @ReplaceReferencesWithLiteral("${'$'}{ANSWER}0")
                val bigger: Int = externalSource()

                fun probe(): Int = answer + bigger
            """,
            "462",
        )
    }
}
