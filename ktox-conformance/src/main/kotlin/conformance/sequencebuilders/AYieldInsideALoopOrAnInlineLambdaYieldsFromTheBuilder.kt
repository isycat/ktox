package conformance.sequencebuilders.ayieldinsidealooporaninlinelambdayieldsfromthebuilder

fun probe(): String {
    val looped = sequence {
        for (x in listOf(1, 2, 3)) {
            if (x > 1) yield(x * 10)
        }
        listOf(7, 8).forEach { yield(it) }
        listOf(9, 10).forEachIndexed { i, v -> if (i == 1) yield(v) }
        repeat(2) { yield(it + 100) }
    }.toList()
    return "" + looped
}
