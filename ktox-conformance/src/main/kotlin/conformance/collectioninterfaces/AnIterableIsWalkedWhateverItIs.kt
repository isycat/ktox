package conformance.collectioninterfaces.aniterableiswalkedwhateveritis

fun <T> count(items: Iterable<T>): Int {
    var n = 0
    for (item in items) n += 1
    return n
}

fun <T> joined(items: Iterable<T>): String {
    val out = StringBuilder()
    for (item in items) out.append(item).append(";")
    return out.toString()
}

fun probe(): String {
    val map = mapOf("a" to 1, "b" to 2)
    return "" + count(listOf(1, 2, 3)) + count(setOf(1, 2)) + count(map.keys) + count(map.values) + count(1..4) +
        count(map.entries) + "|" + joined(listOf("x", "y")) + joined(setOf(1, 2)) + joined(map.keys) + joined(map.values) +
        joined(3 downTo 1) + joined(mutableListOf(1.5)) + joined(listOf<Int>())
}
