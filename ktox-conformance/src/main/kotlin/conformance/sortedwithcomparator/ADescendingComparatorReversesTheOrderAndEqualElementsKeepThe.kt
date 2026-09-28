package conformance.sortedwithcomparator.adescendingcomparatorreversestheorderandequalelementskeepthe

fun probe(): String {
    val words = listOf("bb", "a", "cc", "d")
    return words.sortedWith { a, b -> b.length - a.length }.joinToString(",")
}
