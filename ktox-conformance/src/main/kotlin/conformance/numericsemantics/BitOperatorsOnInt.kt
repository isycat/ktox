package conformance.numericsemantics.bitoperatorsonint

fun probe(): String {
    val a = 0b1100
    val b = 0b1010
    val m = -1
    return "${a and b}|${a or b}|${a xor b}|${a shl 3}|${a shr 2}|${m ushr 28}|${m shr 1}|${1 shl 31}|${m shl 33}|${a shr 33}"
}
