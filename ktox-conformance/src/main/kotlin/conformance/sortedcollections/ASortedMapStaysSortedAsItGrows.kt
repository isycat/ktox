package conformance.sortedcollections.asortedmapstayssortedasitgrows

class Holder {
    val byRank = sortedMapOf(2 to "b", 1 to "a")

    fun rank(
        key: Int,
        name: String,
    ) {
        byRank[key] = name
    }
}

fun grown(): MutableMap<Int, String> {
    val m = sortedMapOf(2 to "b", 1 to "a")
    m[0] = "z"
    m.put(3, "c")
    m[1] = "A"
    m.remove(2)
    m.putAll(mapOf(9 to "i", 4 to "d"))
    return m
}

fun probe(): String {
    val m = grown()
    val empty = sortedMapOf<Int, String>()
    empty[2] = "two"
    empty[1] = "one"
    val descending = sortedMapOf(compareByDescending<Int> { it }, 1 to "a", 2 to "b")
    descending[3] = "c"
    val byLength = mapOf("ccc" to 3, "a" to 1, "bb" to 2).toSortedMap(compareBy { it.length })
    byLength["dddd"] = 4
    val strings = mapOf("b" to 2, "c" to 3, "a" to 1).toSortedMap()
    val holder = Holder()
    holder.rank(0, "first")
    val plussed = sortedMapOf(2 to "b", 1 to "a") + (0 to "z")
    val minused = sortedMapOf(2 to "b", 1 to "a") - 2
    val entries = m.entries.map { "${it.key}=${it.value}" }
    return "" + m + m.size + m.keys + m.values + entries + (0 in m) + (2 in m) + m[3] + m.keys.first() +
        empty + descending + byLength + strings + holder.byRank + plussed + minused + m.toMap() +
        m.filterKeys { it > 1 } + m.mapValues { it.value.uppercase() } + m.toList() +
        m.toSortedMap(compareByDescending { it }) + m.entries.first().key + m.count { it.key > 1 } +
        m.toMutableMap().also { it[-1] = "m" }
}
