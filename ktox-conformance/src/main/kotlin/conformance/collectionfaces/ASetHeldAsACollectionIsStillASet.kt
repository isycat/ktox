package conformance.collectionfaces.asetheldasacollectionisstillaset

// A value typed Collection<T> or Iterable<T> is still what it was made from: a set compares equal to a set and never to
// a list, hashes as a set, and answers `is Set<*>` through an Any; a list the other way round. The read-only functions
// answer lists, whatever they were given.
fun describe(xs: Collection<Int>): String {
    val held: Any = xs
    return "${xs == setOf(1, 2)} ${xs == listOf(1, 2)} ${xs.hashCode() == setOf(1, 2).hashCode()} ${held is Set<*>} ${held is List<*>} $xs"
}

fun total(xs: Iterable<Int>): Int = xs.sumOf { it }

fun probe(): String {
    val set: Collection<Int> = setOf(1, 2)
    val list: Collection<Int> = listOf(1, 2)
    val mutable: MutableCollection<Int> = mutableSetOf(1, 2)
    val throughMutable: Collection<Int> = mutable
    val range: Iterable<Int> = 1..2
    return listOf(
        describe(set),
        describe(list),
        describe(throughMutable),
        describe(range.toList()),
        total(range).toString(),
        (set + 3).toString(),
        set.filter { it > 1 }.toString(),
        set.map { it * 10 }.toString(),
        (set == list).toString(),
        (set.toSet() == setOf(2, 1)).toString(),
        (setOf(1, 2) == listOf(1, 2)).toString(),
        (listOf(1, 2) == setOf(1, 2)).toString(),
        (setOf(1, 2) != listOf(1, 2)).toString(),
    ).joinToString("\n")
}
