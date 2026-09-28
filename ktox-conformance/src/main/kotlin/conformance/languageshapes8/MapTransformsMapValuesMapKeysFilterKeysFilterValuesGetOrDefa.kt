package conformance.languageshapes8.maptransformsmapvaluesmapkeysfilterkeysfiltervaluesgetordefa

fun probe(): String {
    val m = mutableMapOf("a" to 1, "b" to 2, "c" to 3)
    val doubled = m.mapValues { it.value * 2 }
    val upperKeys = m.mapKeys { it.key.uppercase() }
    val filtered = m.filterKeys { it != "b" }
    val byValue = m.filterValues { it > 1 }
    val d = m.getOrDefault("z", 0) + m.getOrElse("y") { 10 }
    val counts = mutableMapOf<Char, Int>()
    for (ch in "mississippi") counts[ch] = (counts[ch] ?: 0) + 1
    val top = counts.entries.sortedByDescending { it.value }.take(2).map { "" + it.key + it.value }
    m.remove("a")
    m["d"] = 4
    m.putAll(mapOf("e" to 5))
    val pairs = m.toList()
    val maxKey = m.maxByOrNull { it.value }?.key
    val flags = "" + m.any { it.value > 4 } + m.all { it.value > 0 } + m.count { it.key > "c" }
    return "" + doubled + upperKeys + filtered + byValue + "|" + d + "|" + counts + top + "|" + pairs + maxKey + "|" + flags
}
