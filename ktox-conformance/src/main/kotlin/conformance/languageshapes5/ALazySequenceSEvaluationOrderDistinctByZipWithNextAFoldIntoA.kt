package conformance.languageshapes5.alazysequencesevaluationorderdistinctbyzipwithnextafoldintoa

fun probe(): String {
    var log = ""
    val r = listOf(1, 2, 3, 4).asSequence().map { log += "m" + it; it * 10 }.filter { log += "f" + it; it > 10 }.first()
    val eager = listOf(1, 2, 3).map { it + 1 }.filter { it % 2 == 0 }
    val dist = listOf("aa", "b", "cc", "ddd").distinctBy { it.length }
    val diffs = listOf(1, 4, 9, 16).zipWithNext { a, b -> b - a }
    val counts = "mississippi".fold(mutableMapOf<Char, Int>()) { acc, c -> acc[c] = (acc[c] ?: 0) + 1; acc }
    val top = counts.entries.maxByOrNull { it.value }
    val ordered = listOf("bb", "a", "ccc", "dd").sortedWith(compareBy<String> { it.length }.thenByDescending { it })
    val idx = listOf(5, 6, 7).indexOfFirst { it > 5 } + listOf(5, 6, 7).indexOfLast { it < 7 }
    val any = listOf(1, 2).any { it > 1 } && listOf(1, 2).all { it > 0 } && listOf<Int>().none()
    return "" + r + ":" + log + "|" + eager + "|" + dist + "|" + diffs + "|" + top?.key + top?.value + "|" + ordered + "|" + idx + "|" + any
}
