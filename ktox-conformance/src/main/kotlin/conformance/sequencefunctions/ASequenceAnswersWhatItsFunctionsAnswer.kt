package conformance.sequencefunctions.asequenceanswerswhatitsfunctionsanswer

// A sequence's searches through a transform, its measures through a comparator, the pairs it unzips into, the
// sequence it is with an element more or fewer, and its indexed maps.
fun probe(): String {
    val xs = sequenceOf(3, 1, 4, 1, 5)
    val empty = emptySequence<Int>()
    val none: Sequence<Int>? = null
    return listOf(
        xs.firstNotNullOf { if (it > 3) it * 10 else null },
        xs.firstNotNullOfOrNull { if (it > 9) it else null },
        runCatching { xs.firstNotNullOf { if (it > 9) it else null } }.exceptionOrNull()?.message,
        xs.maxOfWith(compareBy { it % 3 }) { it * 2 },
        empty.maxOfWithOrNull(naturalOrder()) { it },
        xs.minOfWith(compareByDescending { it }) { it - 1 },
        xs.minOfWithOrNull(reverseOrder()) { "n$it" },
        sequenceOf(1 to "a", 2 to "b").unzip(),
        xs.plusElement(6).toList(),
        xs.minusElement(1).toList(),
        none.orEmpty().count(),
        xs.orEmpty().count(),
        xs.mapIndexedNotNull { i, x -> if (i % 2 == 0) x * i else null }.toList(),
        xs.flatMapIndexed { i, x -> List(i) { x } }.toList(),
        xs.flatMapIndexed { i, x -> sequenceOf(i, x).take(i) }.toList(),
        xs.requireNoNulls().toList(),
    ).joinToString("|")
}
