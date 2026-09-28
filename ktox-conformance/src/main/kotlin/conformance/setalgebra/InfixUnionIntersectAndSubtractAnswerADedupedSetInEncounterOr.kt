package conformance.setalgebra.infixunionintersectandsubtractansweradedupedsetinencounteror

fun probe(): String {
    val a = setOf(3, 1, 2)
    val b = setOf(2, 4)
    val u = a union b
    val i = a intersect b
    val s = a subtract b
    var uo = ""
    for (x in u) uo = uo + x + ","
    var io = ""
    for (x in i) io = io + x + ","
    var so = ""
    for (x in s) so = so + x + ","
    return "" + uo + "|" + io + "|" + so + "|" + u.size + "|" + i.size + "|" + s.size
}
