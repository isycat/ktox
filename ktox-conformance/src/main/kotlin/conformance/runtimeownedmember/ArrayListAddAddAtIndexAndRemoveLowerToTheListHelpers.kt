package conformance.runtimeownedmember.arraylistaddaddatindexandremovelowertothelisthelpers

fun probe(): String {
    val l = ArrayList<String>()
    l.add("a")
    l.add("b")
    l.add(0, "z")
    val removed = l.remove("a")
    return "" + removed + " " + l.joinToString(",") + " " + l.size
}
