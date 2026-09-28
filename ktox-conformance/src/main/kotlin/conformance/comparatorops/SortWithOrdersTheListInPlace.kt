package conformance.comparatorops.sortwithordersthelistinplace

fun probe(): String {
    val values = mutableListOf(5, 1, 4, 2)
    values.sortWith { a, b -> a - b }
    return values.joinToString(",")
}
