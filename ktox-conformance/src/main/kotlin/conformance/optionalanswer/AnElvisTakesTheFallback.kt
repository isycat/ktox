package conformance.optionalanswer.anelvistakesthefallback

fun probe(): String {
    val values = listOf(4, 9, 2)
    val empty = listOf<Int>()
    return "${values.firstOrNull() ?: 0},${empty.firstOrNull() ?: 0}," +
        "${empty.maxOrNull() ?: -1}"
}
