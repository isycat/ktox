package conformance.grouping.agroupingcountsfoldsandreduceseachkeyselements

class Fetch(val key: String, val n: Int)

data class Key(val id: String)

fun probe(): String {
    val items = listOf(Fetch("a", 1), Fetch("b", 2), Fetch("a", 3))
    val counts = items.groupingBy { it.key }.eachCount()
    val sums = items.groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
    val best = items.groupingBy { it.key }.reduce { _, acc, e -> if (e.n > acc.n) e else acc }
    val sumsInto = items.groupingBy { it.key }.foldTo(mutableMapOf("c" to 100), 0) { acc, e -> acc + e.n }
    val seeded = items.groupingBy { it.key }.fold({ k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
    val countsInto = items.groupingBy { it.key }.eachCountTo(mutableMapOf("a" to 10))
    val byRecord = items.groupingBy { Key(it.key) }.eachCount()
    val letters = "mississippi".groupingBy { it }.eachCount()
    return listOf(
        "a=" + counts.getValue("a") + ",b=" + counts.getValue("b"),
        "a=" + sums.getValue("a") + ",b=" + sums.getValue("b"),
        "a=" + best.getValue("a").n + ",b=" + best.getValue("b").n,
        "a=" + sumsInto.getValue("a") + ",b=" + sumsInto.getValue("b") + ",c=" + sumsInto.getValue("c"),
        "a=" + seeded.getValue("a") + ",b=" + seeded.getValue("b"),
        "a=" + countsInto.getValue("a") + ",b=" + countsInto.getValue("b"),
        "size=" + byRecord.size + ",a=" + byRecord.getValue(Key("a")),
        "" + letters,
    ).joinToString("|")
}
