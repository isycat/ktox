package conformance.languageshapes7.kotlinmathpowsqrtfloorceiltruncateroundtointroundtolongabssi

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.truncate

fun probe(): String {
    val a = 2.0.pow(10).toInt()
    val b = sqrt(144.0).toInt()
    val c = floor(-1.5).toInt()
    val d = ceil(-1.5).toInt()
    val e = truncate(-1.7).toInt()
    val f = 2.5.roundToInt() + 3.5.roundToInt() + (-2.5).roundToInt()
    val g = 7.7.roundToLong()
    val h = abs(-3) + abs(-2.5).toInt()
    val i = sign(-4.0).toInt() + sign(0.0).toInt() + sign(9.0).toInt()
    val j = hypot(3.0, 4.0).toInt()
    val k = (PI * 100).toInt()
    val l = minOf(3, 1, 2) + maxOf(3, 1, 2)
    val m = 10.coerceIn(1, 5) + (-3).coerceAtLeast(0) + 9.coerceAtMost(4)
    val n = (0.1 + 0.2 == 0.3)
    val o = 7 / 2 + 7 % 2 + (-7) / 2 + (7.0 / 2).toInt()
    val p = Double.NaN.isNaN()
    val q = (1.0 / 0).isInfinite()
    return "" + a + b + "|" + c + d + e + "|" + f + g + "|" + h + i + j + "|" + k + l + m + "|" + n + o + p + q + "|" + 3.7.toInt() + (-3.7).toInt() + 255.toString(16) + 5.toDouble()
}
