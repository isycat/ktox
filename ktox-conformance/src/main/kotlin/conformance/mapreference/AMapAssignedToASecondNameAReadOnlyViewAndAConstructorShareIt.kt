package conformance.mapreference.amapassignedtoasecondnameareadonlyviewandaconstructorshareit

class Holder(val m: MutableMap<String, Int>)

fun probe(): String {
    val a = mutableMapOf<String, Int>()
    val b = a
    val view: Map<String, Int> = a
    val h = Holder(a)
    b["x"] = 1
    h.m["y"] = 2
    a["z"] = 3
    return "" + a.size + "|" + view.size + "|" + h.m.size + "|" + view.containsKey("y") + "|" + b.containsKey("z")
}
