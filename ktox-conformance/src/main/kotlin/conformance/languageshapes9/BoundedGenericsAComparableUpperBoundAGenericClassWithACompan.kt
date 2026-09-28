package conformance.languageshapes9.boundedgenericsacomparableupperboundagenericclasswithacompan

fun <T : Comparable<T>> largest(items: List<T>): T? {
    var best: T? = null
    for (item in items) {
        val b = best
        if (b == null || item > b) best = item
    }
    return best
}

class Box<T>(val value: T) {
    fun <R> map(f: (T) -> R): Box<R> = Box(f(value))

    companion object {
        fun <T> of(v: T): Box<T> = Box(v)
    }
}

fun countAll(items: List<*>): Int = items.size

fun <T> T?.orDefault(d: T): T = this ?: d

fun probe(): String {
    val l1 = largest(listOf(3, 9, 2))
    val l2 = largest(listOf("pear", "apple", "zoo"))
    val l3 = largest(emptyList<Int>())
    val b = Box.of(21).map { it * 2 }.map { "v" + it }
    val star = countAll(listOf(1, "a", null))
    val n: String? = null
    val d = n.orDefault("dflt") + "x".orDefault("y")
    return "" + l1 + l2 + l3 + "|" + b.value + star + d
}
