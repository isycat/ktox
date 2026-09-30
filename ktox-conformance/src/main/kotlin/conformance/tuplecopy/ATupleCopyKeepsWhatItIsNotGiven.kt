package conformance.tuplecopy.atuplecopykeepswhatitisnotgiven

var reads = 0

fun pair(): Pair<String, Int> {
    reads++
    return "a" to 1
}

fun probe(): String {
    val ps = listOf("a" to 1, "b" to 2)
    val second = ps.first().copy(second = 9)
    val first = ps.last().copy(first = "z")
    val both = ps.first().copy("q", 7)
    val same = ps.first().copy()
    val triple = Triple(1, "x", true).copy(third = false)
    val middle = Triple(1, "x", true).copy(second = "y")
    val once = pair().copy(second = 5)
    return "" + second + first + both + same + triple + middle + once + reads + (same == ps.first())
}
