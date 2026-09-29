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

/**
 * Kotlin's comparison of two Chars: exactly -1, 0 or 1 (the JVM's Intrinsics.compare), where the `<` a target has on
 * the one-character string lua and JS hold a Char as, or on C++'s char, orders but does not count.
 */
internal val COMPARE_CHARS =
    SharedRule(
        "__ktox_compareChars",
        """
        fun __ktox_compareChars(a: Char, b: Char): Int {
            if (a < b) return -1
            if (a > b) return 1
            return 0
        }
        """.trimIndent(),
    )

/**
 * Kotlin's comparison of two Booleans: false orders before true, and the answer is -1, 0 or 1. lua compares no two
 * booleans at all ("attempt to compare two boolean values"), and a call of `compareTo` on one reached the String's.
 */
internal val COMPARE_BOOLEANS =
    SharedRule(
        "__ktox_compareBooleans",
        """
        fun __ktox_compareBooleans(a: Boolean, b: Boolean): Int {
            if (a == b) return 0
            if (a) return 1
            return -1
        }
        """.trimIndent(),
    )

/**
 * Kotlin's `mod`, the remainder that takes the DIVISOR's sign (`(-7).mod(3)` is 2), against `%`, whose result takes
 * the dividend's (-1). One per type the receiver can be, since each is a different function in Kotlin.
 */
internal val MOD_INT =
    SharedRule(
        "__ktox_modInt",
        """
        fun __ktox_modInt(a: Int, b: Int): Int {
            val r = a % b
            return if (r != 0 && (r < 0) != (b < 0)) r + b else r
        }
        """.trimIndent(),
    )

internal val MOD_LONG =
    SharedRule(
        "__ktox_modLong",
        """
        fun __ktox_modLong(a: Long, b: Long): Long {
            val r = a % b
            return if (r != 0L && (r < 0L) != (b < 0L)) r + b else r
        }
        """.trimIndent(),
    )

internal val MOD_DOUBLE =
    SharedRule(
        "__ktox_modDouble",
        """
        fun __ktox_modDouble(a: Double, b: Double): Double {
            val r = a % b
            return if (r != 0.0 && (r < 0.0) != (b < 0.0)) r + b else r
        }
        """.trimIndent(),
    )

/** Kotlin's `floorDiv`, the quotient rounded toward NEGATIVE infinity (`(-7).floorDiv(3)` is -3, where `/` gives -2). */
internal val FLOOR_DIV_INT =
    SharedRule(
        "__ktox_floorDivInt",
        """
        fun __ktox_floorDivInt(a: Int, b: Int): Int {
            val q = a / b
            return if (a % b != 0 && (a < 0) != (b < 0)) q - 1 else q
        }
        """.trimIndent(),
    )

internal val FLOOR_DIV_LONG =
    SharedRule(
        "__ktox_floorDivLong",
        """
        fun __ktox_floorDivLong(a: Long, b: Long): Long {
            val q = a / b
            return if (a % b != 0L && (a < 0L) != (b < 0L)) q - 1L else q
        }
        """.trimIndent(),
    )

/**
 * Kotlin's `Double.isNaN()`, `isInfinite()` and `isFinite()`, by the IEEE facts every target's arithmetic keeps: a NaN
 * is the one value unequal to itself, and `v - v` is 0.0 exactly when `v` is finite (an infinity minus itself is NaN).
 * No constant is spelled, so no target needs one.
 */
internal val IS_NAN = SharedRule("__ktox_isNaN", "fun __ktox_isNaN(v: Double): Boolean = v != v")

internal val IS_INFINITE = SharedRule("__ktox_isInfinite", "fun __ktox_isInfinite(v: Double): Boolean = v == v && v - v != v - v")

internal val IS_FINITE = SharedRule("__ktox_isFinite", "fun __ktox_isFinite(v: Double): Boolean = v - v == v - v")

/**
 * Int's bit counts and single-bit extractions, Kotlin's, by walking the 32 bits with `ushr` and `and` - no arithmetic
 * that could overflow, since a rule's body is not analyzed and so is not wrapped.
 */
internal val COUNT_ONE_BITS =
    SharedRule(
        "__ktox_countOneBits",
        """
        fun __ktox_countOneBits(v: Int): Int {
            var n: Int = 0
            var k: Int = 0
            while (k < 32) {
                if ((v ushr k) and 1 == 1) n += 1
                k += 1
            }
            return n
        }
        """.trimIndent(),
    )

internal val COUNT_LEADING_ZERO_BITS =
    SharedRule(
        "__ktox_countLeadingZeroBits",
        """
        fun __ktox_countLeadingZeroBits(v: Int): Int {
            var n: Int = 0
            var k: Int = 31
            while (k >= 0 && (v ushr k) and 1 == 0) {
                n += 1
                k -= 1
            }
            return n
        }
        """.trimIndent(),
    )

internal val COUNT_TRAILING_ZERO_BITS =
    SharedRule(
        "__ktox_countTrailingZeroBits",
        """
        fun __ktox_countTrailingZeroBits(v: Int): Int {
            var n: Int = 0
            while (n < 32 && (v ushr n) and 1 == 0) n += 1
            return n
        }
        """.trimIndent(),
    )

internal val TAKE_HIGHEST_ONE_BIT =
    SharedRule(
        "__ktox_takeHighestOneBit",
        """
        fun __ktox_takeHighestOneBit(v: Int): Int {
            var k: Int = 31
            while (k >= 0 && (v ushr k) and 1 == 0) k -= 1
            return if (k < 0) 0 else 1 shl k
        }
        """.trimIndent(),
    )

internal val TAKE_LOWEST_ONE_BIT =
    SharedRule(
        "__ktox_takeLowestOneBit",
        """
        fun __ktox_takeLowestOneBit(v: Int): Int {
            var k: Int = 0
            while (k < 32 && (v ushr k) and 1 == 0) k += 1
            return if (k == 32) 0 else 1 shl k
        }
        """.trimIndent(),
    )

internal val ROTATE_LEFT = SharedRule("__ktox_rotateLeft", "fun __ktox_rotateLeft(v: Int, n: Int): Int = (v shl n) or (v ushr (32 - n))")

internal val ROTATE_RIGHT = SharedRule("__ktox_rotateRight", "fun __ktox_rotateRight(v: Int, n: Int): Int = (v ushr n) or (v shl (32 - n))")
