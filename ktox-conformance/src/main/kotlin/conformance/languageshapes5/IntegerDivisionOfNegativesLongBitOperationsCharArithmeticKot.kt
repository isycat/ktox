package conformance.languageshapes5.integerdivisionofnegativeslongbitoperationschararithmetickot

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

fun probe(): String {
    val a = "" + (-7) / 2 + "," + (-7) % 2 + "," + 7 % -2 + "," + (-7).floorDiv(2) + "," + (-7).mod(2)
    val big = 3_000_000_000L + 1L
    val b = "" + big + "," + (big / 7) + "," + (Int.MAX_VALUE + 1) + "," + (Int.MAX_VALUE.toLong() + 1)
    val c = "" + (5 shl 2) + "," + (-16 shr 2) + "," + (-16 ushr 28) + "," + (6 and 3) + "," + (6 or 3) + "," + (6 xor 3) + "," + 5.inv()
    val d = "" + ('a' + 2) + "," + ('z' - 'a') + "," + ('c' - 1) + "," + 'A'.code + "," + 98.toChar()
    val e = "" + abs(-2.5) + "," + max(3, 9) + "," + min(2.0, 1.5) + "," + 2.0.pow(10).toInt() + "," + sqrt(2.0).roundToInt() + "," + 2.5.roundToInt() + "," + (-2.5).roundToInt() + "," + 7.0 / 2 + "," + 7 / 2 + "," + (7 / 2).toDouble()
    val f = "" + 1e3 + "," + 1.0e-5 + "," + 123456789.0 + "," + 0.1 + 0.2 + "," + (0.1 + 0.2) + "," + 100.0.toInt() + "," + 3.99.toInt() + "," + (-3.99).toInt()
    return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f
}
