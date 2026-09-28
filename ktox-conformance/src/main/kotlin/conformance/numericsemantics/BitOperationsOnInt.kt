package conformance.numericsemantics.bitoperationsonint

fun probe(): String {
    val a = 0b1100
    val b = 0b1010
    val m = -1
    return "${a and b}|${a or b}|${a xor b}|${a shl 3}|${a shr 2}|${m ushr 28}|${a.inv()}|${m shr 1}|${1 shl 31}"
}
