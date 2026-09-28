package conformance.languageshapes7.destructuringcomponentnonaplainclasspairsinlambdasandloopsma

class Span(val start: Int, val end: Int) {
    operator fun component1(): Int = start
    operator fun component2(): Int = end
}

infix fun Int.divmod(d: Int): Pair<Int, Int> = Pair(this / d, this % d)

fun probe(): String {
    val (s, e) = Span(3, 9)
    val pairs = listOf("a" to 1, "b" to 2)
    val joined = pairs.joinToString(",") { (k, v) -> k + v }
    val m = mapOf("x" to 10, "y" to 20)
    var walked = ""
    for ((k, v) in m) walked += k + v
    val (first, _, third) = Triple(1, 2, 3)
    val swapped = pairs.map { (k, v) -> v to k }
    val (q, r) = 17 divmod 5
    var nested = ""
    for ((i, p) in pairs.withIndex()) nested += "" + i + p.first
    val lambda = { (a, b): Pair<Int, Int> -> a * b }
    return "" + s + e + "|" + joined + "|" + walked + "|" + first + third + "|" + swapped + "|" + q + r + "|" + nested + "|" + lambda(3 to 4) + m.entries.joinToString("") { (k, v) -> k + (v / 10) }
}
