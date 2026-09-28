package conformance.numericsemantics.conversions

fun probe(): String {
    val n = -3.7
    val p = 3.7
    val big = 3000000000L
    val huge = 1e10
    val neg = -1e10
    return "${n.toInt()}|${p.toInt()}|${big.toInt()}|${huge.toInt()}|${neg.toInt()}|${n.toLong()}|${(65).toChar()}|${'A'.code}|${(-3000000000L).toInt()}|${4294967297L.toInt()}|${big.toShort()}|${big.toByte()}|${70000.toShort()}|${300.toByte()}"
}
