package conformance.languageshapes4.setalgebraandlistarithmetic

fun probe(): String {
    val a = setOf(1, 2, 3)
    val b = setOf(3, 4)
    val u = a union b
    val i = a intersect b
    val d = a subtract b
    val plus = a + 9
    val minus = a - 1
    val list = listOf(1, 2, 2, 3) - listOf(2)
    return u.sorted().joinToString("") + "|" + i.joinToString("") + "|" + d.sorted().joinToString("") + "|" + plus.size + minus.size + "|" + list.joinToString("") + "|" + a.containsAll(listOf(1, 3)) + (5 in a) + "|" + (listOf(1, 2) + listOf(3)).joinToString("")
}
