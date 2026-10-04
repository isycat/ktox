package conformance.sequenceinto.asequenceaddstothecollectionitisgiven

// A sequence's `...To` functions add what they answer to the collection they are given, which keeps what it held
// and stays a set when it is one, and answer that collection.
fun probe(): String {
    val xs = sequenceOf(3, 1, 4, 1, 5)
    val words = sequenceOf("apple", "bob", "cat", "avocado")
    return listOf(
        xs.filterTo(mutableListOf(0)) { it > 2 },
        xs.filterTo(mutableSetOf(4)) { it > 2 },
        xs.filterNotTo(mutableSetOf()) { it > 2 },
        xs.filterIndexedTo(mutableListOf()) { i, x -> i % 2 == 0 && x > 1 },
        xs.mapTo(mutableSetOf()) { it % 2 },
        xs.mapNotNullTo(mutableListOf()) { if (it > 2) it * 10 else null },
        xs.mapIndexedTo(mutableListOf()) { i, x -> i + x },
        xs.mapIndexedNotNullTo(mutableSetOf()) { i, x -> if (i > 0) x else null },
        words.flatMapTo(mutableSetOf()) { it.toList().take(2) },
        words.flatMapTo(mutableListOf()) { it.asSequence().take(1) },
        words.flatMapIndexedTo(mutableListOf()) { i, w -> w.toList().take(i) },
        words.flatMapIndexedTo(mutableSetOf()) { i, w -> w.asSequence().drop(i).take(1) },
        words.associateTo(mutableMapOf()) { it.first() to it.length },
        words.associateByTo(mutableMapOf()) { it.length },
        words.associateByTo(mutableMapOf(), { it.first() }, { it.length }),
        words.associateWithTo(linkedMapOf()) { it.length },
        words.groupByTo(mutableMapOf()) { it.first() },
        words.groupByTo(mutableMapOf(), { it.length }, { it.first() }),
        words.joinTo(StringBuilder("<"), "/", postfix = ">"),
        words.joinTo(StringBuilder(), limit = 2) { it.uppercase() },
        xs.toCollection(mutableSetOf()),
        xs.toCollection(ArrayList(listOf(7))),
        xs.toHashSet().sorted(),
    ).joinToString("|")
}
