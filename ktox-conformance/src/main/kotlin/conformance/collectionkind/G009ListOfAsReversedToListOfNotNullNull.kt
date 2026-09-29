package conformance.collectionkind.g009listofasreversedtolistofnotnullnull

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

// listOf(1, 2).asReversed()
private fun p01(): String = describe(listOf(1, 2).asReversed())

// buildList { add(1) }
private fun p02(): String = describe(buildList { add(1) })

// List(2) { it }
private fun p03(): String = describe(List(2) { it })

// MutableList(2) { it }
private fun p04(): String = describe(MutableList(2) { it })

// (1..3).toList()
private fun p05(): String = describe((1..3).toList())

// "ab".toList()
private fun p06(): String = describe("ab".toList())

// arrayOf(1, 2).toList()
private fun p07(): String = describe(arrayOf(1, 2).toList())

// arrayOf(1, 2).asList()
private fun p08(): String = describe(arrayOf(1, 2).asList())

// sequenceOf(1).toList()
private fun p09(): String = describe(sequenceOf(1).toList())

// listOfNotNull(1, null)
private fun p10(): String = describe(listOfNotNull(1, null))

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10()).joinToString("\n")
