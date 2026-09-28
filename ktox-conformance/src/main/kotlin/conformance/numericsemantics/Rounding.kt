package conformance.numericsemantics.rounding

import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

fun probe(): String {
    return "${round(2.5)}|${round(3.5)}|${round(-2.5)}|${2.5.roundToInt()}|${(-2.5).roundToInt()}|${3.5.roundToInt()}|${2.5.roundToLong()}|${0.5.roundToInt()}|${(-0.5).roundToInt()}"
}
