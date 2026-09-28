package conformance.stringsurface.atriplesmembersandprintedform

fun probe(): String {
    val t = Triple(1, "b", 2.5)
    val (x, y, z) = t
    return "" + t.first + t.second + t.third + "|" + t.toString() + "|" + x + y + z + "|" + (t == Triple(1, "b", 2.5))
}
