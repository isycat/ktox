package conformance.collectionsinto.thetofunctionsaddtothecollectiontheyaregiven

// The `...To` functions add what they answer to the collection they are given, which keeps what it held, and answer
// that collection.
fun probe(): String {
    val xs = listOf(3, 1, 4, 1, 5)
    val words = listOf("apple", "bob", "cat", "avocado")
    val nullable = listOf(1, null, 2)
    return listOf(
        xs.filterTo(mutableListOf(0)) { it > 2 },
        xs.filterNotTo(mutableSetOf()) { it > 2 },
        nullable.filterNotNullTo(mutableListOf(9)),
        xs.filterIndexedTo(mutableListOf()) { i, x -> i % 2 == 0 && x > 1 },
        xs.mapTo(mutableListOf()) { it * 2 },
        nullable.mapNotNullTo(mutableListOf()) { it?.times(10) },
        xs.mapIndexedTo(mutableListOf()) { i, x -> i + x },
        xs.mapIndexedNotNullTo(mutableListOf()) { i, x -> if (i > 2) x else null },
        words.flatMapTo(mutableSetOf()) { it.toList().take(2) },
        words.flatMapIndexedTo(mutableListOf()) { i, w -> listOf(i, w.length) },
        words.associateTo(mutableMapOf()) { it.first() to it.length },
        words.associateByTo(mutableMapOf()) { it.length },
        words.associateWithTo(linkedMapOf()) { it.length },
        words.groupByTo(mutableMapOf()) { it.first() },
        xs.toCollection(mutableSetOf(7)),
        words.joinTo(StringBuilder("<"), "/", postfix = ">"),
    ).joinToString("|")
}
