package conformance.languageshapes4.functiontypedvalueshandedtomapfiltersortedbyandfriends

fun twice(n: Int): Int = n * 2

fun applyAll(xs: List<Int>, f: (Int) -> Int, keep: (Int) -> Boolean): List<Int> = xs.map(f).filter(keep)

fun probe(): String {
    val f: (Int) -> Int = ::twice
    val g = { n: Int -> n + 1 }
    val isEven: (Int) -> Boolean = { it % 2 == 0 }
    val xs = listOf(3, 1, 2)
    val key: (Int) -> Int = { -it }
    return applyAll(xs, f, isEven).joinToString(",") + "|" + xs.map(g).joinToString(",") + "|" + xs.filter(isEven).size + "|" + xs.sortedBy(key).joinToString(",") + "|" + xs.any(isEven) + xs.count(isEven) + xs.first(isEven)
}
