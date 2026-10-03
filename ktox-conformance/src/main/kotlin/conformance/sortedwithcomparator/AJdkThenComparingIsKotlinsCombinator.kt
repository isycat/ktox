package conformance.sortedwithcomparator.ajdkthencomparingiskotlinscombinator

data class P(val name: String, val age: Int)

fun probe(): String {
    val ws = listOf("bb", "a", "cc", "d")
    val byLength = compareBy<String> { it.length }
    val byLambda = ws.sortedWith(byLength.thenComparing { x, y -> y.compareTo(x) })
    val byValue = ws.sortedWith(byLength.thenComparing(reverseOrder()))
    val ps = listOf(P("b", 2), P("a", 2), P("c", 1), P("dd", 1))
    val byInt = ps.sortedWith(compareBy<P> { it.age }.thenComparingInt { it.name.length }.reversed())
    val byKey = ps.sortedWith(compareBy<P> { it.age }.thenComparing(P::name))
    return "" + byLambda + byValue + byInt.map { it.name } + byKey.map { it.name }
}
