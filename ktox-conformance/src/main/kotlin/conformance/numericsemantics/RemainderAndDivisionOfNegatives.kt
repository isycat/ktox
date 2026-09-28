package conformance.numericsemantics.remainderanddivisionofnegatives

fun probe(): String {
    val a = -7
    val b = 3
    val c = 7
    val d = -3
    val x = -7.5
    return "${a % b}|${c % d}|${a / b}|${c / d}|${x % 2}|${a.rem(b)}|${a.mod(b)}|${a.floorDiv(b)}"
}
