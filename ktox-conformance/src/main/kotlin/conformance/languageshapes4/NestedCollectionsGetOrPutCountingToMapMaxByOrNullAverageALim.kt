package conformance.languageshapes4.nestedcollectionsgetorputcountingtomapmaxbyornullaveragealim

fun probe(): String {
    val groups = mutableMapOf<String, MutableList<Int>>()
    for (n in listOf(1, 2, 3, 4, 5)) groups.getOrPut(if (n % 2 == 0) "even" else "odd") { mutableListOf() }.add(n)
    val counts = mutableMapOf<Char, Int>()
    for (c in "banana") counts[c] = (counts[c] ?: 0) + 1
    val pairs = listOf("a" to 3, "b" to 1, "c" to 2)
    val m = pairs.toMap()
    val best = pairs.maxByOrNull { it.second }
    val worst = pairs.minByOrNull { it.second }
    val avg = listOf(1, 2, 3, 4).average()
    val limited = (1..10).toList().joinToString(", ", "[", "]", 3, "...")
    return groups.entries.joinToString(";") { it.key + "=" + it.value.joinToString("") } + "|" + counts.entries.joinToString(",") { "" + it.key + it.value } + "|" + m["b"] + m.size + "|" + best?.first + worst?.first + "|" + avg + "|" + limited + "|" + m.toList().sortedBy { it.second }.joinToString("") { it.first }
}
