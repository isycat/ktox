package conformance.collectionsinto.anarrayandastringaddtothecollectiontheyaregiven

// An array's and a String's `...To` functions add what they answer to the collection they are given, which keeps
// what it held, and answer that collection.
fun probe(): String {
    val xs = arrayOf(3, 1, 4, 1, 5)
    val words = arrayOf("apple", "bob", "cat", "avocado")
    val nullable = arrayOf(1, null, 2)
    val text = "a1b2c3"
    return listOf(
        xs.filterTo(mutableListOf(0)) { it > 2 },
        xs.filterNotTo(mutableSetOf()) { it > 2 },
        nullable.filterNotNullTo(mutableListOf(9)),
        xs.filterIndexedTo(mutableListOf()) { i, x -> i % 2 == 0 && x > 1 },
        xs.mapTo(mutableListOf()) { it * 2 },
        nullable.mapNotNullTo(mutableListOf()) { it?.times(10) },
        xs.mapIndexedTo(mutableListOf()) { i, x -> i + x },
        words.flatMapTo(mutableSetOf()) { it.toList().take(2) },
        words.associateTo(mutableMapOf()) { it.first() to it.length },
        words.associateByTo(mutableMapOf()) { it.length },
        words.associateWithTo(linkedMapOf()) { it.length },
        words.groupByTo(mutableMapOf()) { it.first() },
        words.joinTo(StringBuilder("<"), "/", postfix = ">"),
        text.filterTo(StringBuilder("=")) { it.isDigit() },
        text.filterNotTo(StringBuilder()) { it.isDigit() },
        text.mapTo(mutableListOf()) { it.uppercaseChar() },
        text.associateByTo(mutableMapOf()) { it.isDigit() },
        text.groupByTo(mutableMapOf()) { it.isDigit() },
    ).joinToString("|")
}
