package conformance.sequenceterminals.asequenceanswersitsterminalsandalgebra

fun probe(): String {
    val sq = sequenceOf(3, 1, 2)
    val least = sq.minOf { it * 2 }
    val most = sq.maxOf { it }
    val leastBy = sq.minByOrNull { -it }
    val mostBy = sq.maxBy { it % 3 }
    val plain = sq.min()
    val plainMax = sq.maxOrNull()
    val ordered = sq.minWith(compareBy { -it })
    val none = emptySequence<Int>().maxOfOrNull { it }
    val joined = (sq + sequenceOf(5)).toList()
    val one = (sq + 9).toList()
    val fromList = (sq + listOf(7, 8)).toList()
    val without = (sq - 1).toList()
    val withoutAll = (sq - listOf(1, 2)).toList()
    var grown = sequenceOf(1)
    grown += 2
    grown += sequenceOf(3)
    val chained = sq.map { it * 10 }.filter { it > 10 }.minOf { it }
    val words = sequenceOf("bb", "a", "ccc").maxBy { it.length }
    return "" + least + most + leastBy + mostBy + plain + plainMax + ordered + none + joined + one + fromList +
        without + withoutAll + grown.toList() + chained + words
}
