package conformance.comparatorvalues.acomparatorisavalueaprogrampassesandkeeps

// A Comparator is a value a program passes to its own functions, keeps in a property and calls `compare` on: a lambda,
// compareBy, naturalOrder, reverseOrder and what reversed and thenBy make of them.
fun <T> pickFirst(items: List<T>, order: Comparator<in T>): T = items.sortedWith(order).first()

fun <T> ordered(a: T, b: T, order: Comparator<T>): String = if (order.compare(a, b) <= 0) "$a,$b" else "$b,$a"

class Ranker(val order: Comparator<String>) {
    fun best(words: List<String>): String = words.maxWith(order)
}

fun probe(): String {
    val byLength: Comparator<String> = compareBy { it.length }
    val reversedLength = byLength.reversed()
    return listOf(
        pickFirst(listOf("ccc", "a", "bb"), byLength),
        pickFirst(listOf(3, 1, 2), reverseOrder()),
        ordered("kiwi", "fig", byLength),
        ordered(5, 9, naturalOrder()),
        Ranker(reversedLength).best(listOf("aa", "b", "ccc")),
        Ranker(byLength.thenBy { it }).best(listOf("ab", "aa", "c")),
        byLength.compare("aaa", "b").toString(),
    ).joinToString("\n")
}
