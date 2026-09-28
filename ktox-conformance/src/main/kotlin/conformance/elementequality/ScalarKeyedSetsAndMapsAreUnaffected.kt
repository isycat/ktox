package conformance.elementequality.scalarkeyedsetsandmapsareunaffected

fun probe(): String {
    val s = setOf(1, 1, 2)
    val m = mutableMapOf("a" to 1)
    m["a"] = 2
    return "${s.size}/${2 in s}/${m.size}/${m["a"]}"
}
