package conformance.languageshapes6.boundedgenericsacomparableboundonanextensionanumberboundonac

fun <T : Comparable<T>> List<T>.topN(n: Int): List<T> = sortedDescending().take(n)

class Box<T : Number>(val items: List<T>) {
    fun total(): Double = items.sumOf { it.toDouble() }
    fun <R> mapAll(f: (T) -> R): List<R> = items.map(f)
}

fun <T> swap(p: Pair<T, T>): Pair<T, T> = Pair(p.second, p.first)

fun <T> firstOr(xs: List<T>, fallback: T): T = if (xs.isEmpty()) fallback else xs[0]

fun <T, R : Comparable<R>> maxOfBy(xs: List<T>, key: (T) -> R): T? = xs.maxByOrNull(key)

fun probe(): String {
    val top = listOf(3, 9, 1, 7).topN(2)
    val box = Box(listOf(1, 2, 3))
    val strs = box.mapAll { "<" + it + ">" }
    val sw = swap(Pair("a", "b"))
    val f = firstOr(listOf<String>(), "none") + firstOr(listOf("x"), "none")
    val longest = maxOfBy(listOf("aa", "b", "ccc")) { it.length }
    return "" + top + "|" + box.total() + strs + "|" + sw.first + sw.second + "|" + f + "|" + longest + listOf("bb", "a").topN(1)
}
