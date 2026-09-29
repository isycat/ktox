package conformance.collectionkind.g008setofpartitionfirsttolistofsublist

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

// setOf(1, 2).partition { it > 1 }.first
private fun p01(): String = describe(setOf(1, 2).partition { it > 1 }.first)

// setOf(1, 2).sortedDescending()
private fun p02(): String = describe(setOf(1, 2).sortedDescending())

// setOf(1, 2).asIterable().toList()
private fun p03(): String = describe(setOf(1, 2).asIterable().toList())

// setOf(1, 2).asSequence().toList()
private fun p04(): String = describe(setOf(1, 2).asSequence().toList())

// (setOf(1, 2) as Iterable<Int>) + 3
private fun p05(): String = describe((setOf(1, 2) as Iterable<Int>) + 3)

// (setOf(1, 2) as Iterable<Int>) - 1
private fun p06(): String = describe((setOf(1, 2) as Iterable<Int>) - 1)

// (setOf(1, 2) as Collection<Int>) + listOf(2)
private fun p07(): String = describe((setOf(1, 2) as Collection<Int>) + listOf(2))

// mapOf("a" to 1, "b" to 2).values.toList()
private fun p08(): String = describe(mapOf("a" to 1, "b" to 2).values.toList())

// mapOf("a" to 1, "b" to 2).keys.toList()
private fun p09(): String = describe(mapOf("a" to 1, "b" to 2).keys.toList())

// mapOf("a" to 1, "b" to 2).toList()
private fun p10(): String = describe(mapOf("a" to 1, "b" to 2).toList())

// mapOf("a" to 1, "b" to 2).map { it.key }
private fun p11(): String = describe(mapOf("a" to 1, "b" to 2).map { it.key })

// listOf(1, 2).subList(0, 1)
private fun p12(): String = describe(listOf(1, 2).subList(0, 1))

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
