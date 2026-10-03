package conformance.collectionelementequality.alistofcollectionscomparesitselementsbycontent

// The elements of a list or a set that are themselves collections are compared by their contents, as Kotlin's equals
// compares a list, a set (in any order) and a map: in contains, `in`, indexOf, remove, minus, distinct and a set's
// one of each. A data class element is compared by its equals in remove as everywhere.
data class P(val n: Int)

fun probe(): String {
    val lists = listOf(listOf(1), listOf(2), listOf(1))
    val sets = listOf(setOf(1, 2), setOf(3))
    val maps = listOf(mapOf(1 to "a"))
    val shrinking = mutableListOf(listOf(1), listOf(2), listOf(1))
    val removedList = shrinking.remove(listOf(1))
    val records = mutableListOf(P(1), P(2))
    val removedRecord = records.remove(P(1))
    val missing = records.remove(P(9))
    val distinctSets = mutableSetOf<List<Int>>()
    distinctSets.add(listOf(1))
    val addedAgain = distinctSets.add(listOf(1))
    return listOf(
        lists.contains(listOf(1)).toString(),
        (listOf(2) in lists).toString(),
        lists.indexOf(listOf(1)).toString(),
        lists.lastIndexOf(listOf(1)).toString(),
        lists.minusElement(listOf(1)).toString(),
        (lists - listOf(listOf(2))).toString(),
        lists.distinct().toString(),
        lists.toSet().size.toString(),
        sets.contains(setOf(2, 1)).toString(),
        maps.contains(mapOf(1 to "a")).toString(),
        "$removedList $shrinking",
        "$removedRecord $missing $records",
        "$addedAgain ${distinctSets.size}",
        when (listOf(2)) {
            in lists -> "in"
            else -> "out"
        },
    ).joinToString("\n")
}
