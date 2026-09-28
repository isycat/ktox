package conformance.numericsemantics.bitinversion

fun probe(): String {
    val a = 0b1100
    return "${a.inv()}|${(-1).inv()}"
}
