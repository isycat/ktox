package conformance.numericsemantics.conversionsandrounding

import kotlin.math.round
import kotlin.math.roundToInt

fun probe(): String {
    val n = -3.7
    val p = 3.7
    val big = 3000000000L
    val huge = 1e10
    val h = 2.5
    val m = -2.5
    val t = 3.5
    return "${n.toInt()}|${p.toInt()}|${big.toInt()}|${huge.toInt()}|${round(h)}|${round(t)}|${h.roundToInt()}|${m.roundToInt()}|${n.toLong()}|${(65).toChar()}|${'A'.code}|${big.toShort()}|${300.toByte()}"
}
