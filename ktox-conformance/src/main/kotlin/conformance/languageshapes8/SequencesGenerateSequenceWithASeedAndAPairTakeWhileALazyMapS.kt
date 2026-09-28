package conformance.languageshapes8.sequencesgeneratesequencewithaseedandapairtakewhilealazymaps

fun probe(): String {
    val fib = generateSequence(Pair(0, 1)) { Pair(it.second, it.first + it.second) }.map { it.first }.take(10).toList()
    val powers = generateSequence(1) { it * 2 }.takeWhile { it < 100 }.toList()
    val seen = mutableListOf<Int>()
    val firstBig =
        (1..1000).asSequence().map {
            seen.add(it)
            it * it
        }.first { it > 50 }
    val seqSum = sequenceOf(1, 2, 3).filter { it != 2 }.sum()
    val chunks = (1..7).asSequence().chunked(3).map { it.sum() }.toList()
    return "" + fib + powers + firstBig + seen.size + seqSum + chunks
}
