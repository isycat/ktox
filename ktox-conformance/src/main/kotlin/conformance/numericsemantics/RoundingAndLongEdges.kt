package conformance.numericsemantics.roundingandlongedges

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

fun probe(): String {
    val h = 1e10
    val n = -1e10
    val nan = Double.NaN
    val x = 2.0
    val caught = try { nan.roundToInt(); "no" } catch (e: IllegalArgumentException) { "iae" }
    return "${h.roundToInt()}|${n.roundToInt()}|${h.roundToLong()}|${caught}|${x.pow(10)}|${2.5.pow(2.0)}|${h.toLong()}|${(-3.7).toLong()}|${nan.toLong()}|${"3000000000".toLong()}|${"3000000000".toLongOrNull()}|${"x".toLongOrNull()}"
}
