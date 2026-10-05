package conformance.sequencenulls.asequenceholdsanullasanelement

// A null in a sequence is an element like any other - made by sequenceOf, held by a list it was made from, answered
// by a transform or yielded - which every function counts, tests, keeps and hands its lambdas as null; the sequence
// ends where its elements do, not at its first null.
fun probe(): String {
    val listed = listOf(1, null, 2, null).asSequence()
    val made = sequenceOf(1, null, 2, null)
    val mapped = sequenceOf(3, 1, 4).map { if (it > 2) null else it }
    val yielded = sequence { yield(1); yield(null); yield(2) }
    return listOf(
        made.toList(),
        listed.toList(),
        mapped.toList(),
        yielded.toList(),
        listed.map { it == null }.toList(),
        listed.filterNotNull().toList(),
        listed.count(),
        listed.count { it == null },
        listOf(listed.first(), listed.firstOrNull { it == null }, listed.last(), listed.elementAt(1)),
        buildList { for (x in listed) add(x == null) },
        listOf(listed.contains(null), listed.indexOf(null), listed.lastIndexOf(null)),
        listed.distinct().toList(),
        listed.joinToString(),
        listed.sortedBy { it ?: 0 }.toList(),
        listed.take(3).toList(),
        listed.drop(1).toList(),
        listed.zip(made).toList(),
        listed.groupBy { it == null },
        listed.associateWith { it == null },
        listed.chunked(3).toList(),
        listed.windowed(2).toList(),
        listed.fold("") { acc, x -> acc + x },
        sequenceOf<Int?>(null).single(),
        listOf(listed.any { it == null }, listed.all { it != null }, listed.none { it == null }),
        listed.withIndex().toList(),
        listed.toSet(),
        listed.filter { it == null }.count(),
        listed.mapIndexed { i, x -> x ?: -i }.toList(),
        listed.onEach { }.toList(),
        listed.zipWithNext().toList(),
        listed.plus(null).toList(),
        listed.ifEmpty { sequenceOf(9) }.toList(),
        made.iterator().let { it.next(); it.next() },
    ).joinToString("|")
}
