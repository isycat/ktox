package conformance.setalgebra.thedotformonalistreceiverdedupesthesameway

fun probe(): String {
    val xs = listOf(3, 1, 2, 3)
    val ys = listOf(2, 4)
    val u = xs.union(ys)
    val i = xs.intersect(ys)
    val s = xs.subtract(ys)
    var uo = ""
    for (x in u) uo = uo + x + ","
    var io = ""
    for (x in i) io = io + x + ","
    var so = ""
    for (x in s) so = so + x + ","
    return "" + uo + "|" + io + "|" + so
}
