package conformance.mapplusassign.amapplusassignaddsapairamaporpairs

// `+=` on a read-only map variable rebinds it to the map plus a pair, plus another map (whose values win), or plus a
// collection of pairs; a property's `+=` goes through its getter and setter the same way. The map bound before stays.
class Tags {
    var byName: Map<String, Int> = mapOf("a" to 1)
    val history = mutableListOf<Map<String, Int>>()
}

fun probe(): String {
    var m = mapOf("a" to 1)
    val before = m
    m += "b" to 2
    m += mapOf("a" to 10, "c" to 3)
    m += listOf("d" to 4, "b" to 20)
    val tags = Tags()
    tags.byName += "x" to 9
    tags.byName += mapOf("x" to 90, "y" to 8)
    tags.history += tags.byName
    var keyed = mapOf(1 to "one")
    keyed += 2 to "two"
    return listOf(m, before, tags.byName, tags.history, keyed).joinToString("|")
}
