package conformance.numericsemantics.remainderanddivisionoperatorsonnegatives

fun probe(): String {
    val a = -7
    val b = 3
    val c = 7
    val d = -3
    val x = -7.5
    val y = 7.5
    return "${a % b}|${c % d}|${a / b}|${c / d}|${x % 2}|${y % -2}|${a % -3}|${-8 / 3}"
}
