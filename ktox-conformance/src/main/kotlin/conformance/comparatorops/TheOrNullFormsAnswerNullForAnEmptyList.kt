package conformance.comparatorops.theornullformsanswernullforanemptylist

fun probe(): String {
    val empty = emptyList<Int>()
    val some = listOf(3, 9, 4)
    return "" + empty.maxWithOrNull { a, b -> a - b } + "," + empty.minWithOrNull { a, b -> a - b } +
        "," + some.maxWithOrNull { a, b -> a - b } + "," + some.minWithOrNull { a, b -> a - b }
}
