package conformance.sortedcollections.asortedmapholdsonekeyofwhatitscomparatorcannottellapart

fun probe(): String {
    val byLength = compareBy<String> { it.length }
    val m = sortedMapOf(byLength, "ab" to 1, "cd" to 2, "e" to 3)
    val before = m["zz"]
    val had = m.containsKey("qq")
    m["xy"] = 9
    val removed = m.remove("pq")
    val sorted = mapOf("ab" to 1, "cd" to 2).toSortedMap(byLength)
    return "" + before + "," + had + "," + removed + "," + m + "," + sorted + "," + m.keys
}
