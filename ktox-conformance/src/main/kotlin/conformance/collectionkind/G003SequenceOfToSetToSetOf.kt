package conformance.collectionkind.g003sequenceoftosettosetof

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

// sequenceOf(1, 2, 1).toSet()
private fun p01(): String = describe(sequenceOf(1, 2, 1).toSet())

// "abca".toSet()
private fun p02(): String = describe("abca".toSet())

// (1..3).toSet()
private fun p03(): String = describe((1..3).toSet())

// setOf(1, 2).toSet()
private fun p04(): String = describe(setOf(1, 2).toSet())

// setOf(1, 2).toMutableSet()
private fun p05(): String = describe(setOf(1, 2).toMutableSet())

// setOf(1) + 2
private fun p06(): String = describe(setOf(1) + 2)

// setOf(1) + 1
private fun p07(): String = describe(setOf(1) + 1)

// setOf(1) + listOf(2, 3)
private fun p08(): String = describe(setOf(1) + listOf(2, 3))

// setOf(1) + setOf(2)
private fun p09(): String = describe(setOf(1) + setOf(2))

// setOf(1).plus(2)
private fun p10(): String = describe(setOf(1).plus(2))

// setOf(1).plusElement(2)
private fun p11(): String = describe(setOf(1).plusElement(2))

// setOf(1, 2) - 1
private fun p12(): String = describe(setOf(1, 2) - 1)

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
