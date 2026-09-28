package conformance.languageshapes9.numbersintoverflowinaproductalongproductanegativeremainderfl

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

fun probe(): String {
    val over = 100_000 * 100_000
    val longMul = 100_000L * 100_000L
    val negMod = -7 % 3
    val fdiv = (-7).floorDiv(2)
    val m = (-7).mod(3)
    val clamp = 15.coerceIn(0, 10)
    val r = 2.5.roundToInt()
    val r2 = (-2.5).roundToInt()
    val a = abs(-9)
    val p = 2.0.pow(10).toInt()
    val h = hypot(3.0, 4.0)
    val b = 300.toByte()
    val s = 70000.toShort()
    val c = 'A' + 2
    val code = 'z'.code
    val back = 98.toChar()
    val trunc = (-3.9).toInt()
    return "" + over + "|" + longMul + "|" + negMod + fdiv + m + clamp + r + r2 + a + p + h + "|" + b + s + c + code + back + trunc
}
