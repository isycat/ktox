package conformance.collectionkind.g007setofsortedtosetofwithindextolist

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

// setOf(2, 1).sorted()
private fun p01(): String = describe(setOf(2, 1).sorted())

// setOf(2, 1).sortedBy { it }
private fun p02(): String = describe(setOf(2, 1).sortedBy { it })

// setOf(1, 2).reversed()
private fun p03(): String = describe(setOf(1, 2).reversed())

// setOf(1, 2).distinct()
private fun p04(): String = describe(setOf(1, 2).distinct())

// setOf(1, 2).take(1)
private fun p05(): String = describe(setOf(1, 2).take(1))

// setOf(1, 2).drop(1)
private fun p06(): String = describe(setOf(1, 2).drop(1))

// setOf(1, 2).shuffled().sorted()
private fun p07(): String = describe(setOf(1, 2).shuffled().sorted())

// setOf(1, 2).mapNotNull { it }
private fun p08(): String = describe(setOf(1, 2).mapNotNull { it })

// setOf(1, 2).zip(listOf(1, 2))
private fun p09(): String = describe(setOf(1, 2).zip(listOf(1, 2)))

// setOf(1, 2).chunked(1)
private fun p10(): String = describe(setOf(1, 2).chunked(1))

// setOf(1, 2).windowed(1)
private fun p11(): String = describe(setOf(1, 2).windowed(1))

// setOf(1, 2).withIndex().toList().map { it.value }
private fun p12(): String = describe(setOf(1, 2).withIndex().toList().map { it.value })

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
