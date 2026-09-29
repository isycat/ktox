package conformance.collectionkind.g001setoftosetofnotnullnull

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

// setOf(1, 2)
private fun p01(): String = describe(setOf(1, 2))

// setOf<Int>()
private fun p02(): String = describe(setOf<Int>())

// setOf(1)
private fun p03(): String = describe(setOf(1))

// emptySet<Int>()
private fun p04(): String = describe(emptySet<Int>())

// mutableSetOf(1, 2)
private fun p05(): String = describe(mutableSetOf(1, 2))

// mutableSetOf<Int>()
private fun p06(): String = describe(mutableSetOf<Int>())

// hashSetOf(1, 2)
private fun p07(): String = describe(hashSetOf(1, 2))

// hashSetOf<Int>()
private fun p08(): String = describe(hashSetOf<Int>())

// linkedSetOf(1, 2)
private fun p09(): String = describe(linkedSetOf(1, 2))

// linkedSetOf<Int>()
private fun p10(): String = describe(linkedSetOf<Int>())

// sortedSetOf(2, 1)
private fun p11(): String = describe(sortedSetOf(2, 1))

// setOfNotNull(1, null, 2)
private fun p12(): String = describe(setOfNotNull(1, null, 2))

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
