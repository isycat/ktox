package conformance.linkedset.plusminusandsortedonasetansweraskotlindoes

fun probe(): String {
    val base = setOf(3, 1, 2)
    val plus = base + 2
    val plusNew = base + 4
    val minus = base - 1
    var order = ""
    for (x in plusNew) order = order + x + ","
    val sortedFirst = base.sorted().first()
    return "" + plus.size + "|" + plusNew.size + "|" + minus.size + "|" + order + "|" + sortedFirst
}
