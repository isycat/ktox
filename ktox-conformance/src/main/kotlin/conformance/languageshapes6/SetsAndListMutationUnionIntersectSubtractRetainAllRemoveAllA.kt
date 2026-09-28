package conformance.languageshapes6.setsandlistmutationunionintersectsubtractretainallremovealla

fun probe(): String {
    val a = setOf(1, 2, 3)
    val b = setOf(3, 4)
    val u = a union b
    val i = a intersect b
    val d = a subtract b
    val all = a.containsAll(listOf(1, 2))
    val ms = a.toMutableSet()
    ms.retainAll(listOf(2, 3, 9))
    ms.add(2)
    val ml = mutableListOf(5, 6, 7, 8)
    ml.removeAll { it % 2 == 0 }
    ml.add(0, 1)
    ml[1] = 55
    ml.removeAt(ml.size - 1)
    ml.addAll(listOf(9, 9))
    val idx = "" + ml.indexOf(9) + ml.lastIndexOf(9) + ml.indexOf(42)
    val sub = listOf(1, 2, 3, 4).subList(1, 3)
    val rev = mutableListOf(1, 2, 3)
    rev.reverse()
    val filled = MutableList(3) { 0 }
    filled.fill(4)
    val swapped = mutableListOf("a", "b", "c")
    val t = swapped[0]
    swapped[0] = swapped[2]
    swapped[2] = t
    return "" + u + i + d + all + "|" + ms.sorted() + "|" + ml + idx + "|" + sub + rev + filled + swapped + "|" + (a - 1) + (a + 7).size + listOf(1, 2, 2).toSet().size
}
