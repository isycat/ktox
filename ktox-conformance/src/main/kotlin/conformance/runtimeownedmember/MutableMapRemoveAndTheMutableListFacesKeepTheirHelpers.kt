package conformance.runtimeownedmember.mutablemapremoveandthemutablelistfaceskeeptheirhelpers

fun probe(): String {
    val m: MutableMap<String, Int> = mutableMapOf("a" to 1, "b" to 2)
    val removed = m.remove("a")
    val l = mutableListOf("a", "b", "c")
    val gone = l.remove("b")
    val first = l.removeAt(0)
    l.add("d")
    l.add(0, "z")
    return "" + removed + " " + m.size + " " + m.containsKey("a") + " | " + gone + " " + first + " " + l.joinToString(",")
}
