package conformance.listdestructuring.alistisdestructuredbyposition

// A list or an array is destructured by position, component1 being its first element: in a declaration, a loop and a
// lambda, into as many names as it is destructured into, skipped ones included - and a list shorter than that throws,
// as Kotlin's componentN does. A pair keeps its own components.
fun probe(): String {
    val out = mutableListOf<String>()
    val (a, b, c) = listOf(1, 2, 3)
    val (x, _, z) = arrayOf("p", "q", "r")
    val (first) = mutableListOf(9, 8)
    val (left, right) = "k=v".split("=")
    out += "$a$b$c $x$z $first $left$right"
    out += runCatching {
        val (p, q) = listOf(1)
        p + q
    }.isFailure.toString()
    val (word, number) = Pair("one", 1)
    out += "$word$number"
    for ((m, n) in listOf(listOf(1, 2), listOf(3, 4))) out += "$m$n"
    for ((only) in listOf(listOf(7, 8))) out += "$only"
    out += listOf(listOf(5, 6)).map { (s, t) -> s * t }.toString()
    out += listOf(listOf(9, 10)).map { (head) -> head }.toString()
    out += listOf("a=1", "b=2").map { it.split("=") }.map { (k, v) -> k + v }.toString()
    out += runCatching { for ((p, q) in listOf(listOf(1))) out += "$p$q" }.isFailure.toString()
    out += runCatching { listOf(listOf(1)).map { (p, q) -> p + q } }.isFailure.toString()
    return out.joinToString(" ")
}
