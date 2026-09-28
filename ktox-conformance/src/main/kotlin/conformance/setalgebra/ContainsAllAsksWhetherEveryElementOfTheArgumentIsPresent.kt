package conformance.setalgebra.containsallaskswhethereveryelementoftheargumentispresent

fun probe(): String {
    val xs = listOf(1, 2, 3)
    val s = setOf(1, 2)
    return "" + xs.containsAll(listOf(1, 3)) + "|" + xs.containsAll(listOf(1, 9)) +
        "|" + s.containsAll(listOf(1, 2)) + "|" + s.containsAll(listOf(3))
}
