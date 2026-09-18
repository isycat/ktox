package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPsiFactory

/**
 * A rule every target must obey, written ONCE as Kotlin.
 *
 * Kotlin's own semantics — how a number compares, how a Double prints — are the same in every target; only the
 * SPELLING differs. Writing such a rule into each runtime library repeats it per language, which is three copies to
 * keep in step today and one more for every language after that, each free to drift: the numeric comparison and the
 * Double form were both written three times before this existed.
 *
 * So the rule is Kotlin here, synthesized into the file that needs it ([SharedRule.source]), and every target renders
 * it with what it already renders for a person's own code. A language module learns nothing, and a new language
 * inherits the rule by existing.
 *
 * What CANNOT be written this way is a primitive the Kotlin itself would need and no target agrees on (the decimal
 * digits of a double). Those stay per-language, as small as the rule can make them.
 */
internal class KtoxSharedRules(
    private val file: KtFile,
    private val factory: KtPsiFactory,
) {
    private val synthesized = LinkedHashMap<String, KtNamedFunction>()

    /**
     * The name of [rule]'s function, written into this file the first time it is asked for. The declaration carries
     * [KtoxLoweringPass.SYNTHESIZED_DECLARATION], and its body is ordinary Kotlin the lowerings below it still see.
     */
    fun require(rule: SharedRule): String {
        synthesized[rule.functionName]?.let { return rule.functionName }
        val function = factory.createFunction(rule.source)
        // FIRST in the file, before anything that calls it: C++ reads a translation unit in order and will not call a
        // function it has not seen, and lua defines a global where the definition RUNS, so early is right there too.
        val anchor = file.declarations.firstOrNull()
        val added =
            if (anchor != null) {
                (file.addBefore(function, anchor) as KtNamedFunction).also { file.addBefore(factory.createNewLine(2), anchor) }
            } else {
                file.add(function) as KtNamedFunction
            }
        added.putUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION, true)
        synthesized[rule.functionName] = added
        return rule.functionName
    }

    /** The functions written into this file, in the order they were asked for. */
    fun functions(): List<KtNamedFunction> = synthesized.values.toList()
}

/** One [KtoxSharedRules] rule: the function's name, and the Kotlin that is it. */
internal class SharedRule(
    val functionName: String,
    val source: String,
)

/**
 * Kotlin's comparison of two NUMBERS, which is a TOTAL order and not the `<` the targets have: it answers exactly -1,
 * 0 and 1, a NaN is greater than every number and equal to itself, and -0.0 is less than 0.0. A bare `<` answers
 * "equal" for all three of those.
 */
internal val COMPARE_NUMBERS =
    SharedRule(
        "__ktox_compareNumbers",
        """
        fun __ktox_compareNumbers(a: Double, b: Double): Int {
            if (a < b) return -1
            if (a > b) return 1
            val aIsNaN = a != a
            val bIsNaN = b != b
            if (aIsNaN || bIsNaN) {
                if (aIsNaN && bIsNaN) return 0
                return if (aIsNaN) 1 else -1
            }
            if (a == 0.0 && b == 0.0) {
                val aIsNegative = 1.0 / a < 0.0
                val bIsNegative = 1.0 / b < 0.0
                if (aIsNegative != bIsNegative) return if (aIsNegative) -1 else 1
            }
            return 0
        }
        """.trimIndent(),
    )
