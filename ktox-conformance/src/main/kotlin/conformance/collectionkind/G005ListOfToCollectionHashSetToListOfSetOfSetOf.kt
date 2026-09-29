package conformance.collectionkind.g005listoftocollectionhashsettolistofsetofsetof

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

// listOf(1, 1).toCollection(HashSet())
private fun p01(): String = describe(listOf(1, 1).toCollection(HashSet()))

// setOf(1, 2).also { }
private fun p02(): String = describe(setOf(1, 2).also { })

// setOf(1, 2).apply { }
private fun p03(): String = describe(setOf(1, 2).apply { })

// setOf(1, 2).onEach { }
private fun p04(): String = describe(setOf(1, 2).onEach { })

// setOf(1, 2).ifEmpty { setOf(9) }
private fun p05(): String = describe(setOf(1, 2).ifEmpty { setOf(9) })

// emptySet<Int>().ifEmpty { setOf(9) }
private fun p06(): String = describe(emptySet<Int>().ifEmpty { setOf(9) })

// setOf(1, 2).let { it }
private fun p07(): String = describe(setOf(1, 2).let { it })

// setOf(1, 2).takeIf { true }!!
private fun p08(): String = describe(setOf(1, 2).takeIf { true }!!)

// (null as Set<Int>?).orEmpty()
private fun p09(): String = describe((null as Set<Int>?).orEmpty())

// setOf(setOf(1)).first()
private fun p10(): String = describe(setOf(setOf(1)).first())

// mapOf("a" to setOf(1)).getValue("a")
private fun p11(): String = describe(mapOf("a" to setOf(1)).getValue("a"))

// listOf(setOf(1), setOf(2)).last()
private fun p12(): String = describe(listOf(setOf(1), setOf(2)).last())

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
