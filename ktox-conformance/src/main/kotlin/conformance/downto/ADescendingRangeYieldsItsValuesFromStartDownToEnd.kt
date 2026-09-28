package conformance.downto.adescendingrangeyieldsitsvaluesfromstartdowntoend

fun probe(): String {
    val down = (5 downTo 1).map { it }
    val total = (5 downTo 1).sumOf { it }
    val none = (1 downTo 5).map { it }
    val up = (1..3).map { it }
    var loop = ""
    for (i in 3 downTo 1) loop = loop + i
    return down.joinToString(",") + "|" + total + "|" + none.size + "|" + up.joinToString(",") + "|" + loop
}
