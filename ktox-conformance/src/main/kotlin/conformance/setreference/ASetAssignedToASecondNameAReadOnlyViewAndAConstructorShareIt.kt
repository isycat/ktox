package conformance.setreference.asetassignedtoasecondnameareadonlyviewandaconstructorshareit

class Holder(val s: MutableSet<Int>)

fun probe(): String {
    val a = mutableSetOf(1)
    val b = a
    val view: Set<Int> = a
    val h = Holder(a)
    b.add(2)
    h.s.add(3)
    a.remove(1)
    return "" + a.size + "|" + view.size + "|" + h.s.size + "|" + (2 in view) + "|" + (1 in b)
}
