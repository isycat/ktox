package conformance.sequencecoverage.thelessersequencefunctionsanswerkotlins

import kotlin.random.Random

// The sequence functions no other program asks for, each as Kotlin answers it: searches from either end, single
// elements, reductions with and without an index and an initial value, the extremes by every kind of selector and
// comparator, sorts, sums, the To functions, the type filters, windows with a transform, zips, shuffles, the
// sequence a function makes, and joins of numbers and of characters, which ask each element whether it is a Char.
open class Animal(val name: String)

class Cat(name: String) : Animal(name)

fun probe(): String {
    val sq = sequenceOf(3, 1, 4, 1, 5)
    val words = sequenceOf("bb", "a", "ccc")
    val empty = emptySequence<Int>()
    val mixed = sequenceOf<Any>(1, "a", 2, Cat("tom"), Animal("rex"))
    return listOf(
        sq.asSequence().toList(),
        sq.associate { it to it * 2 },
        sq.associateBy { it % 2 },
        sq.associateBy({ it % 2 }, { it * 10 }),
        sq.average(),
        sq.chunked(2) { it.sum() }.toList(),
        listOf(sq.elementAtOrNull(2), sq.elementAtOrNull(9), sq.firstOrNull(), empty.firstOrNull()),
        buildList { sq.forEach { add(it * 10) } },
        mixed.filterIsInstance<Int>().toList(),
        mixed.filterIsInstance<Animal>().map { it.name }.toList(),
        mixed.filterIsInstanceTo(mutableListOf<String>()),
        sequenceOf(1, null, 2).filterNotNullTo(mutableListOf(0)),
        listOf(sq.find { it > 3 }, sq.findLast { it < 3 }),
        sq.flatMap { listOf(it, -it) }.take(4).toList(),
        sq.foldIndexed(0) { i, acc, x -> acc + i * x },
        buildList { sq.forEachIndexed { i, x -> add(i + x) } },
        words.groupBy({ it.length }, { it.uppercase() }),
        listOf(sq.indexOfFirst { it == 1 }, sq.indexOfLast { it == 1 }, sq.lastIndexOf(1)),
        listOf(sq.lastOrNull(), empty.lastOrNull(), sq.lastOrNull { it < 2 }, sq.last { it > 3 }),
        listOf(sq.max(), sq.maxByOrNull { -it }, empty.maxByOrNull { it }),
        listOf(sq.maxOf { it * 1.5 }, sq.maxOf { it + 0.5f }, sq.maxOfOrNull { it * 0.5 }, sq.maxOfOrNull { it + 0.5f }),
        listOf(sq.maxWith(compareBy { -it }), empty.maxWithOrNull(naturalOrder()), sq.minBy { -it }),
        listOf(sq.minOf { it * 1.5 }, sq.minOf { it + 0.5f }, sq.minOfOrNull { it * 0.5 }, sq.minOfOrNull { it + 0.5f }),
        listOf(words.minOfOrNull { it }, empty.minOrNull(), sq.minWithOrNull(reverseOrder())),
        (sq - arrayOf(1, 5)).toList(),
        (sq - sequenceOf(3)).toList(),
        (sq + arrayOf(9)).toList(),
        listOf(sq.none(), empty.none()),
        buildList { sq.onEachIndexed { i, x -> add(i * x) }.toList() },
        listOf(sq.reduceIndexed { i, acc, x -> acc + i * x }, empty.reduceIndexedOrNull { _, acc, x -> acc + x }, sq.reduceOrNull { a, b -> a * b }),
        sq.runningFoldIndexed(0) { i, acc, x -> acc + i + x }.toList(),
        sq.runningReduce { a, b -> a + b }.toList(),
        sq.runningReduceIndexed { i, a, b -> a + i * b }.toList(),
        sq.scanIndexed(1) { i, acc, x -> acc * (x + i) }.toList(),
        sq.shuffled().sorted().toList(),
        sq.shuffled(Random(7)).toList(),
        listOf(sequenceOf(8).single(), empty.singleOrNull(), sq.singleOrNull(), sq.singleOrNull { it == 4 }, sq.single { it == 5 }),
        words.sortedByDescending { it.length }.toList(),
        sq.sortedDescending().toList(),
        listOf(sq.sumBy { it * 2 }, sq.sumByDouble { it * 0.25 }, sq.sumOf { it * 0.25 }, sq.sumOf { it.toLong() }),
        sq.toMutableSet(),
        sq.toSortedSet(),
        words.toSortedSet(compareBy { it.length }),
        sq.windowed(2, 2, partialWindows = true) { it.joinToString("+") }.toList(),
        sq.zip(words) { n, w -> w + n }.toList(),
        Sequence { listOf(7, 8).iterator() }.toList(),
        generateSequence { null as Int? }.toList(),
        sequenceOf(1, 2, 3).joinToString("-"),
        sequenceOf('p', 'q').joinToString(""),
    ).joinToString("|")
}
