package conformance.mapfunctions.amapanswersitspredicatesandtakespairs

// A map's predicates and its flatMap read its entries; `+` and `putAll` take a pair, a map or a list of pairs.
fun probe(): String {
    val m = mapOf("a" to 1, "b" to 2, "c" to 3)
    val built = mutableMapOf("z" to 0)
    built.putAll(listOf("y" to 1, "x" to 2))
    return listOf(
        m.all { it.value > 0 },
        m.any { it.key == "b" },
        m.count { it.value % 2 == 1 },
        m.none { it.value > 5 },
        m.flatMap { listOf(it.key, it.value.toString()) },
        m + ("d" to 4),
        m + mapOf("a" to 9),
        m + listOf("q" to 7, "a" to 0),
        m - "b",
        built,
        m.toMutableMap().apply { put("e", 5) },
    ).joinToString("|")
}
