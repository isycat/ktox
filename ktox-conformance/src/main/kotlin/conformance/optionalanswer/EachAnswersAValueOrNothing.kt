package conformance.optionalanswer.eachanswersavalueornothing

fun probe(): String {
    val values = listOf(4, 9, 2)
    val empty = listOf<Int>()
    return "${values.firstOrNull()},${values.lastOrNull()},${values.minOrNull()}," +
        "${values.maxOrNull()},${empty.firstOrNull()},${empty.lastOrNull()}," +
        "${empty.minOrNull()},${empty.maxOrNull()}"
}
