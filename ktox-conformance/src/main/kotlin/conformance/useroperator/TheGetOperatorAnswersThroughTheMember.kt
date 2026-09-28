package conformance.useroperator.thegetoperatoranswersthroughthemember

class V3(val x: Int, val y: Int) {
    operator fun get(i: Int): Int = if (i == 0) x else y
}

fun probe(): String {
    val a = V3(7, 8)
    return "" + a[0] + a[1]
}
