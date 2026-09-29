package conformance.collectioninterfaces.amutablecollectionischangedinbulk

fun <T> bulk(target: MutableCollection<T>, more: Collection<T>, fewer: Collection<T>): String {
    val added = target.addAll(more)
    val first = "" + target
    val removed = target.removeAll(fewer)
    val second = "" + target
    val kept = target.retainAll(more)
    val third = "" + target
    target.clear()
    return "" + added + first + removed + second + kept + third + target.size + target.isEmpty()
}

fun probe(): String =
    bulk(mutableListOf(1, 2), listOf(2, 3), setOf(1)) + "|" + bulk(mutableSetOf(1, 2), listOf(2, 3), setOf(1)) + "|" +
        bulk(mutableSetOf(1, 2), setOf(1, 2), listOf(9))
