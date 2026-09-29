package conformance.collectionkind.g002setofnotnullintnulltointarrayoftoset

private fun kindOf(value: Any?): String =
    when (value) {
        is Set<*> -> "set"
        is List<*> -> "list"
        is Collection<*> -> "collection"
        else -> "other"
    }
private fun describe(value: Any): String {
    val collection = value as Collection<*>
    val grown: MutableCollection<Any?> = if (value is Set<*>) value.toMutableSet() else (value as List<*>).toMutableList()
    val first = collection.firstOrNull()
    val addedAgain = if (first != null) grown.add(first) else false
    val asList = value == collection.toList()
    val asSet = value == collection.toSet()
    return kindOf(value) + (value is Set<*>) + (value is List<*>) + (value is Collection<*>) + (value is Iterable<*>) +
        collection.size + addedAgain + grown.size + asList + asSet + value
}

// setOfNotNull<Int>(null)
private fun p01(): String = describe(setOfNotNull<Int>(null))

// HashSet<Int>()
private fun p02(): String = describe(HashSet<Int>())

// LinkedHashSet<Int>()
private fun p03(): String = describe(LinkedHashSet<Int>())

// HashSet(listOf(1, 2))
private fun p04(): String = describe(HashSet(listOf(1, 2)))

// LinkedHashSet(listOf(1, 2))
private fun p05(): String = describe(LinkedHashSet(listOf(1, 2)))

// buildSet { add(1); add(1); add(2) }
private fun p06(): String = describe(buildSet { add(1); add(1); add(2) })

// listOf(1, 2, 1).toSet()
private fun p07(): String = describe(listOf(1, 2, 1).toSet())

// listOf(1, 2, 1).toMutableSet()
private fun p08(): String = describe(listOf(1, 2, 1).toMutableSet())

// listOf(1, 2, 1).toHashSet()
private fun p09(): String = describe(listOf(1, 2, 1).toHashSet())

// emptyList<Int>().toSet()
private fun p10(): String = describe(emptyList<Int>().toSet())

// arrayOf(1, 2, 1).toSet()
private fun p11(): String = describe(arrayOf(1, 2, 1).toSet())

// intArrayOf(1, 2, 1).toSet()
private fun p12(): String = describe(intArrayOf(1, 2, 1).toSet())

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
