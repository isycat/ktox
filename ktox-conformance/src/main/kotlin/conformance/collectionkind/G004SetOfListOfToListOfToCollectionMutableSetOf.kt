package conformance.collectionkind.g004setoflistoftolistoftocollectionmutablesetof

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

// setOf(1, 2) - listOf(1)
private fun p01(): String = describe(setOf(1, 2) - listOf(1))

// setOf(1, 2).minus(2)
private fun p02(): String = describe(setOf(1, 2).minus(2))

// setOf(1, 2).minusElement(2)
private fun p03(): String = describe(setOf(1, 2).minusElement(2))

// setOf(1) union listOf(2)
private fun p04(): String = describe(setOf(1) union listOf(2))

// listOf(1, 1) union listOf(2)
private fun p05(): String = describe(listOf(1, 1) union listOf(2))

// setOf(1, 2) intersect listOf(2)
private fun p06(): String = describe(setOf(1, 2) intersect listOf(2))

// listOf(1, 2, 2) intersect setOf(2)
private fun p07(): String = describe(listOf(1, 2, 2) intersect setOf(2))

// setOf(1, 2) subtract listOf(2)
private fun p08(): String = describe(setOf(1, 2) subtract listOf(2))

// listOf(1, 2, 2) subtract listOf(1)
private fun p09(): String = describe(listOf(1, 2, 2) subtract listOf(1))

// listOf(1, 2, 3).filterTo(mutableSetOf()) { it > 1 }
private fun p10(): String = describe(listOf(1, 2, 3).filterTo(mutableSetOf()) { it > 1 })

// listOf(1, 2, 3).mapTo(mutableSetOf()) { it % 2 }
private fun p11(): String = describe(listOf(1, 2, 3).mapTo(mutableSetOf()) { it % 2 })

// listOf(1, 1).toCollection(mutableSetOf())
private fun p12(): String = describe(listOf(1, 1).toCollection(mutableSetOf()))

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
