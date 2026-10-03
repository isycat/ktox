package conformance.mathfunctions.themathfunctionsanswerwhatkotlinanswers

import kotlin.math.IEEErem
import kotlin.math.absoluteValue
import kotlin.math.acos
import kotlin.math.acosh
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.atanh
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.log
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.nextDown
import kotlin.math.nextTowards
import kotlin.math.nextUp
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.math.ulp
import kotlin.math.withSign

// The trigonometric, hyperbolic, exponential and logarithmic functions, and a Double's neighbours, as Kotlin answers
// them. Each value is given in millionths, rounded: every target computes in IEEE doubles, and an integer prints alike.
fun micro(x: Double): Long = (x * 1_000_000).roundToLong()

fun probe(): String =
    listOf(
        micro(sin(0.5)), micro(cos(0.5)), micro(tan(0.5)),
        micro(asin(0.5)), micro(acos(0.5)), micro(atan(0.5)), micro(atan2(1.0, 2.0)),
        micro(sinh(0.5)), micro(cosh(0.5)), micro(tanh(0.5)),
        micro(asinh(0.5)), micro(acosh(1.5)), micro(atanh(0.5)),
        micro(exp(0.5)), micro(expm1(0.5)), micro(ln(1.5)), micro(ln1p(0.5)),
        micro(log(8.0, 2.0)), micro(log10(1000.0)), micro(log2(8.0)),
        micro(5.0.IEEErem(3.0)), micro(3.0.withSign(-1.0)), micro((-2.5).withSign(1)),
    ).joinToString(",") + "|" +
        listOf(
            1.0.nextUp() > 1.0, 1.0.nextDown() < 1.0, 1.0.nextTowards(2.0) == 1.0.nextUp(), 1.0.nextTowards(0.0) == 1.0.nextDown(),
            1.0.nextUp() - 1.0 == 1.0.ulp, 0.0.ulp > 0.0, ln(0.0) == Double.NEGATIVE_INFINITY, acos(2.0).isNaN(),
        ).joinToString(",") + "|" +
        // The exact neighbours: a power of two's lower one is half as far as its upper one, and a binade's ulp is one.
        listOf(
            1.0.nextDown() == 0.9999999999999999, 1.5.ulp == 1.0.ulp, 1.5.nextUp() == 1.5 + 1.0.ulp, 2.0.ulp == 2 * 1.0.ulp,
            (-1.0).nextUp() == -0.9999999999999999, (-1.5).nextDown() == -1.5 - 1.0.ulp, Double.MAX_VALUE.nextUp().isInfinite(),
            0.0.nextDown() == -Double.MIN_VALUE, Double.MIN_VALUE.nextDown() == 0.0, Double.MIN_VALUE.ulp == Double.MIN_VALUE,
        ).joinToString(",") + "|" + listOf((-7).sign, 0.sign, 9.sign, (-7).absoluteValue).joinToString(",") + "|" +
        listOf((-2.5).sign, 0.0.sign, 4.0.sign, (-2.5).absoluteValue).joinToString(",")
