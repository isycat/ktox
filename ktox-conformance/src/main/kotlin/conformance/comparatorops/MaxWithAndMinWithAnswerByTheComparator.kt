package conformance.comparatorops.maxwithandminwithanswerbythecomparator

fun probe(): String {
    val words = listOf("bb", "a", "cccc", "dd")
    return words.maxWith { a, b -> a.length - b.length } + "," +
        words.minWith { a, b -> a.length - b.length }
}
