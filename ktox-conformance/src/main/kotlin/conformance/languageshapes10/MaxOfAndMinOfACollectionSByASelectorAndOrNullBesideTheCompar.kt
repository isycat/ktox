package conformance.languageshapes10.maxofandminofacollectionsbyaselectorandornullbesidethecompar

class Version(val major: Int, val minor: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = if (major != other.major) major - other.major else minor - other.minor

    override fun toString(): String = "" + major + "." + minor
}

fun probe(): String {
    val xs = listOf(3, 9, 4)
    val words = listOf("pear", "fig", "banana")
    val hi = xs.maxOf { it * 2 }
    val lo = xs.minOf { it - 1 }
    val longest = words.maxOf { it.length }
    val shortest = words.minOf { it.length }
    val none = emptyList<Int>().maxOfOrNull { it }
    val some = xs.minOfOrNull { it * 10 }
    val word = maxOf("kiwi", "apple")
    val first = minOf("kiwi", "apple", "zebra")
    val newest = maxOf(Version(1, 2), Version(1, 10), Version(0, 99))
    val oldest = minOf(Version(2, 0), Version(1, 5))
    val numbers = maxOf(3, 8) + minOf(2.5, 1.5)
    return listOf<Any?>(hi, lo, longest, shortest, none, some, word, first, newest, oldest, numbers).joinToString(",")
}
