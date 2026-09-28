package conformance.languageshapes6.mapskeyedbydataclassescountinggetorputmapvaluesfilterkeyssor

data class Pos(val x: Int, val y: Int)

fun probe(): String {
    val counts = mutableMapOf<Pos, Int>()
    for (p in listOf(Pos(0, 0), Pos(1, 1), Pos(0, 0))) counts[p] = (counts[p] ?: 0) + 1
    val names = mutableMapOf<String, MutableList<Int>>()
    names.getOrPut("a") { mutableListOf() }.add(1)
    names.getOrPut("a") { mutableListOf() }.add(2)
    val doubled = counts.mapValues { it.value * 2 }
    val big = counts.filterKeys { it.x == 0 }
    val order = mapOf("b" to 2, "a" to 3, "c" to 1).entries.sortedByDescending { it.value }.map { it.key }
    val merged = mapOf("k" to 1) + mapOf("j" to 2)
    val less = merged - "k"
    val sum = merged.values.sum()
    val keys = merged.keys.sorted()
    var walk = ""
    for ((k, v) in mapOf("p" to 1, "q" to 2)) walk += k + v
    return "" + counts[Pos(0, 0)] + counts.size + "|" + names["a"] + "|" + doubled[Pos(1, 1)] + big.size + "|" + order + "|" + merged.size + less + sum + keys + "|" + walk + counts.containsKey(Pos(9, 9)) + (Pos(1, 1) in counts)
}
