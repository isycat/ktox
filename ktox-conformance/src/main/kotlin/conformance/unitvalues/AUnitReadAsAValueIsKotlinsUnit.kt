package conformance.unitvalues.aunitreadasavalueiskotlinsunit

var count = 0

fun bump() {
    count++
}

fun answer(): Any = bump()

fun early(flag: Boolean): Any {
    if (flag) return bump()
    return "no"
}

fun <T> keep(value: T): T = value

class Holder {
    val made: () -> Any = { bump() }
}

fun probe(): String {
    val u = bump()
    val v: Any = bump()
    val w = run { bump() }
    val x = if (count > 0) bump() else bump()
    val maybe: String? = "s"
    val y = maybe?.let { bump() }
    val list = listOf(Unit, bump(), keep(bump()))
    val mapped = listOf(1, 2).map { bump() }
    val held = Holder().made()
    return "" + u + "," + v + "," + w + "," + x + "," + y + "," + (u == Unit) + "," + list + "," + mapped + "," +
        answer() + "," + early(true) + "," + early(false) + "," + held + "," + "$u" + "," + Unit + "," +
        (1..3).forEach { }.toString() + "," + count
}
