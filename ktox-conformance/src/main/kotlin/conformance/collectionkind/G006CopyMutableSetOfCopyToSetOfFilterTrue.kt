package conformance.collectionkind.g006copymutablesetofcopytosetoffiltertrue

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

// run { val copy = mutableSetOf(1); copy.add(2); copy }
private fun p01(): String = describe(run { val copy = mutableSetOf(1); copy.add(2); copy })

// run { val copy = mutableSetOf(1); copy += 2; copy }
private fun p02(): String = describe(run { val copy = mutableSetOf(1); copy += 2; copy })

// listOf(1, 2).toList()
private fun p03(): String = describe(listOf(1, 2).toList())

// listOf(1, 2)
private fun p04(): String = describe(listOf(1, 2))

// emptyList<Int>()
private fun p05(): String = describe(emptyList<Int>())

// mutableListOf<Int>()
private fun p06(): String = describe(mutableListOf<Int>())

// mutableListOf(1)
private fun p07(): String = describe(mutableListOf(1))

// arrayListOf(1)
private fun p08(): String = describe(arrayListOf(1))

// setOf(1, 2).toList()
private fun p09(): String = describe(setOf(1, 2).toList())

// setOf(1, 2).toMutableList()
private fun p10(): String = describe(setOf(1, 2).toMutableList())

// setOf(1, 2).map { it }
private fun p11(): String = describe(setOf(1, 2).map { it })

// setOf(1, 2).filter { true }
private fun p12(): String = describe(setOf(1, 2).filter { true })

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
