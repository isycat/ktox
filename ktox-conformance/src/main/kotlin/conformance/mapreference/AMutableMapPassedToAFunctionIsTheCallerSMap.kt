package conformance.mapreference.amutablemappassedtoafunctionisthecallersmap

fun putOne(m: MutableMap<String, Int>) {
    m["one"] = 1
}

fun probe(): String {
    val m = mutableMapOf<String, Int>()
    putOne(m)
    return "" + m.size + "|" + m.containsKey("one")
}
