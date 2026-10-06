package conformance.collectiondestinations.thetofunctionsfillthedestinationtheyaregiven

// Each `...To` function adds to the destination it is given, keeps what the destination already held, and answers the
// destination itself - a list appends, a set holds each value once, a map keeps a key's last value.
fun probe(): String {
    val words = listOf("bb", "a", "ccc", "a", "dd")
    val maybe = listOf("x", null, "y", null)
    val mapped = words.mapTo(mutableListOf("start")) { it.length }
    val mappedSet = words.mapTo(mutableSetOf(9)) { it.length }
    val indexed = words.mapIndexedTo(mutableListOf()) { i, w -> "$i$w" }
    val notNull = maybe.mapNotNullTo(mutableListOf("n")) { it?.uppercase() }
    val indexedNotNull = maybe.mapIndexedNotNullTo(mutableSetOf()) { i, w -> w?.let { "$i$it" } }
    val filtered = words.filterTo(mutableListOf("f")) { it.length > 1 }
    val filteredNot = words.filterNotTo(mutableSetOf()) { it.length > 1 }
    val filteredIndexed = words.filterIndexedTo(mutableListOf()) { i, _ -> i % 2 == 0 }
    val nonNull = maybe.filterNotNullTo(mutableListOf("z"))
    val flat = words.flatMapTo(mutableListOf()) { listOf(it, it.length) }
    val flatIndexed = words.flatMapIndexedTo(mutableSetOf()) { i, w -> listOf(i, w.length) }
    val grouped = words.groupByTo(mutableMapOf("zz" to mutableListOf("pre"))) { it.take(1) + it.take(1) }
    val byKey = words.associateByTo(mutableMapOf("q" to "keep")) { it.take(1) }
    val pairs = words.associateTo(mutableMapOf()) { it to it.length }
    val withValue = words.associateWithTo(mutableMapOf("e" to 0)) { it.length }
    val collected = words.toCollection(mutableSetOf("w"))
    val joined = words.joinTo(StringBuilder("<"), separator = "|", postfix = ">")
    val destination = mutableListOf(0)
    val same = listOf(1, 2).mapTo(destination) { it * 10 } === destination
    val fromMap = mapOf(1 to "one", 2 to "two").mapTo(mutableListOf()) { (k, v) -> "$k=$v" }
    val fromArray = arrayOf(3, 1, 2).filterTo(mutableListOf()) { it > 1 }
    return listOf(
        mapped, mappedSet, indexed, notNull, indexedNotNull, filtered, filteredNot, filteredIndexed, nonNull, flat,
        flatIndexed, grouped, byKey, pairs, withValue, collected, joined, same, destination, fromMap, fromArray,
    ).toString()
}
