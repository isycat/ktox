package conformance.grouping.thetoformsintoamapholdingentriesanullablekeyanullaccumulator

class Fetch(val key: String, val n: Int)

fun probe(): String {
    val items = listOf(Fetch("a", 1), Fetch("b", 2), Fetch("a", 3))
    val digitsInto =
        items.groupingBy { it.key }.aggregateTo(mutableMapOf("z" to 9)) { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
    val bestInto = items.groupingBy { it.key }.reduceTo(mutableMapOf<String, Fetch>()) { _, acc, e -> if (e.n > acc.n) e else acc }
    val seededInto = items.groupingBy { it.key }.foldTo(mutableMapOf<String, Int>(), { k, _ -> k.length * 100 }, { _, acc, e -> acc + e.n })
    val nullableKeys = listOf("a", null, "b", null).groupingBy { it }.eachCount()
    val nullAcc = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) null else (acc ?: 0) + e.n }
    val lazily = items.asSequence().groupingBy { it.key }.fold(0) { acc, e -> acc + e.n }
    val digits = items.groupingBy { it.key }.aggregate { _, acc: Int?, e, first -> if (first) e.n else acc!! * 10 + e.n }
    return listOf(
        "" + digitsInto,
        "a=" + bestInto.getValue("a").n + ",b=" + bestInto.getValue("b").n,
        "" + seededInto,
        "" + nullableKeys,
        "" + nullAcc,
        "" + lazily,
        "" + digits,
    ).joinToString("|")
}
