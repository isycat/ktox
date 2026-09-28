package conformance.numericsemantics.namedremainderfunctions

fun probe(): String {
    val a = -7
    val b = 3
    return "${a.rem(b)}|${a.mod(b)}|${a.floorDiv(b)}|${(-7.5).mod(2.0)}"
}
