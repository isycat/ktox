package conformance.mapfunctions.adestructuredentrylambdavisitstheentriesinorder

// A map's functions taking a lambda over its entry destructured visit the entries in the order they were put, stop
// where Kotlin's stop, and read a null value as null.
fun probe(): String {
    val m = mutableMapOf("c" to 3, "a" to 1, "e" to 5, "b" to 2, "d" to 4, "f" to 6)
    val held = mapOf("x" to null, "y" to 7, "z" to null)
    val seen = mutableListOf<String>()
    val all = m.all { (k, v) -> seen.add("all $k"); v < 5 }
    val any = m.any { (k, v) -> seen.add("any $k"); v == 2 }
    val none = m.none { (k, v) -> seen.add("none $k"); v > 4 }
    val count = m.count { (k, v) -> seen.add("count $k"); v % 2 == 1 }
    m.forEach { (k, v) -> seen.add("each $k$v") }
    return listOf(
        all,
        any,
        none,
        count,
        m.flatMap { (k, v) -> listOf(k, v.toString()) },
        m.map { (k, v) -> "$k$v" },
        m.filter { (k, v) -> k != "a" && v != 4 },
        held.filter { (_, v) -> v == null },
        held.count { (_, v) -> v == null },
        held.any { (_, v) -> v != null },
        held.all { (_, v) -> v == null },
        held.map { (k, v) -> "$k${v ?: "-"}" },
        held.flatMap { (k, v) -> listOf(k, v) },
        seen,
    ).joinToString("|")
}
