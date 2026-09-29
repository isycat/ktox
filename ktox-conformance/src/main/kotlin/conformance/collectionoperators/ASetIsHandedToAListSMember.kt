package conformance.collectionoperators.asetishandedtoalistsmember

private val few = setOf(1, 2)

fun <T> dropped(from: MutableList<T>, which: Set<T>): Boolean = from.removeAll(which)

fun probe(): String {
    val list = mutableListOf(3, 1, 2, 3)
    val removed = list.removeAll(setOf(3))
    val kept = mutableListOf(3, 1, 2)
    kept.retainAll(few)
    val added = mutableListOf(1)
    added.addAll(setOf(2, 3))
    added.addAll(0, setOf(9))
    val texts = mutableListOf("a", "b")
    return "" + removed + list + kept + added + listOf(1, 2).containsAll(setOf(1)) + listOf(1, 2).containsAll(setOf(5)) +
        listOf(1, 2, 3).intersect(setOf(2)) + listOf(1, 2).union(setOf(3)) + listOf(1, 2).subtract(few) +
        listOf(1, 2).zip(setOf("a", "b")) + dropped(texts, setOf("a")) + texts + setOf(1, 2, 3).containsAll(few) +
        mutableSetOf(1, 2, 3).apply { removeAll(few) } + listOf(few, setOf(3)).flatten()
}
