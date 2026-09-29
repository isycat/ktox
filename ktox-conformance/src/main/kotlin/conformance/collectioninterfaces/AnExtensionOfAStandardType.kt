package conformance.collectioninterfaces.anextensionofastandardtype

fun <T> Sequence<T>.second(): T = drop(1).first()

fun CharSequence.ends(): String = "" + first() + last()

fun <T : Comparable<T>> T.atLeast(other: T): T = if (this < other) other else this

fun IntArray.total(): Int {
    var sum = 0
    for (item in this) sum += item
    return sum
}

fun <T> Array<T>.firstTwo(): List<T> = listOf(this[0], this[1])

fun IntRange.width(): Int = last - first

fun <K, V> Map.Entry<K, V>.shown(): String = "" + key + ":" + value

fun <T> Iterator<T>.takeTwo(): String = "" + next() + next()

fun Comparator<Int>.picks(a: Int, b: Int): Int = if (compare(a, b) >= 0) a else b

fun StringBuilder.shout(): StringBuilder = append("!")

fun Throwable.brief(): String = "E:" + message

fun (() -> Int).twice(): Int = this() + this()

fun <A, B> Pair<A, B>.swapped(): Pair<B, A> = second to first

fun Any?.orDash(): String = this?.toString() ?: "-"

fun Number.doubled(): Double = toDouble() * 2

fun probe(): String {
    val map = mapOf("a" to 1)
    return "" + sequenceOf(1, 2, 3).second() + "abc".ends() + 3.atLeast(5) + "b".atLeast("a") +
        intArrayOf(1, 2, 3).total() + arrayOf("p", "q", "r").firstTwo() + (2..9).width() + map.entries.first().shown() +
        listOf(7, 8, 9).iterator().takeTwo() + compareBy<Int> { -it }.picks(1, 2) + StringBuilder("hey").shout() +
        IllegalStateException("bad").brief() + { 4 }.twice() + (1 to "x").swapped() + null.orDash() + 5.orDash() + 3.doubled()
}
