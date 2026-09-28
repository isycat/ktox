package conformance.languageshapes8.collectiontransformspartitiongroupbyassociatewithrunningfold

fun probe(): String {
    val xs = listOf(5, 3, 8, 1, 9, 2)
    val (evens, odds) = xs.partition { it % 2 == 0 }
    val grouped = xs.groupBy { if (it > 4) "big" else "small" }
    val assoc = xs.associateWith { it * it }
    val running = xs.runningFold(0) { acc, x -> acc + x }
    val scanned = xs.scan(1) { acc, x -> acc * x % 100 }
    val steps = xs.zipWithNext { a, b -> b - a }
    val flat = listOf(listOf(1, 2), listOf(3), emptyList()).flatten()
    val distinct = listOf("apple", "avocado", "banana", "blueberry", "cherry").distinctBy { it.first() }
    val sortedDesc = xs.sortedByDescending { it }
    val reduced = xs.reduce { a, b -> maxOf(a, b) }
    val sums = xs.chunked(2).map { it.sum() }
    val win = xs.windowed(3, 2).map { it.joinToString("") }
    return "" + evens + odds + "|" + grouped + "|" + assoc + "|" + running + "|" + scanned + "|" + steps + "|" + flat + "|" + distinct +
        "|" + sortedDesc + "|" + reduced + "|" + sums + "|" + win
}
