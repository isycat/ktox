package conformance.sequencecoverage.collectionsandmapstakeasequenceastheirelements

// A collection or a map given a sequence takes its elements: added, removed and retained by a mutable one, joined and
// taken away by a list, a set and a map, and put into a map as pairs.
fun probe(): String {
    val list = mutableListOf(1, 2, 3)
    val addedAny = list.addAll(sequenceOf(4, 5))
    list += sequenceOf(6)
    list -= sequenceOf(1)
    val removed = list.removeAll(sequenceOf(2, 99))
    val retained = list.retainAll(sequenceOf(3, 4, 5))
    val emptied = mutableListOf(1).also { it.retainAll(emptySequence()) }
    val iterable: Iterable<Int> = listOf(1, 2)
    val collection: Collection<Int> = listOf(3)
    val set = setOf(1, 2)
    val map = mapOf("a" to 1, "b" to 2)
    val mutableMap = mutableMapOf("x" to 1)
    mutableMap.putAll(sequenceOf("y" to 2))
    mutableMap += sequenceOf("z" to 3)
    mutableMap -= sequenceOf("x")
    return listOf(
        list,
        addedAny,
        removed,
        retained,
        emptied,
        iterable + sequenceOf(3),
        collection + sequenceOf(4, 5),
        iterable - sequenceOf(1),
        iterable - emptySequence(),
        set + sequenceOf(2, 3),
        set - sequenceOf(1),
        map + sequenceOf("c" to 3),
        map - sequenceOf("a"),
        mutableMap,
        sequenceOf("k" to 1, "k" to 2).toMap(),
        sequenceOf("m" to 1).toMap(mutableMapOf("n" to 0)),
    ).joinToString("|")
}
