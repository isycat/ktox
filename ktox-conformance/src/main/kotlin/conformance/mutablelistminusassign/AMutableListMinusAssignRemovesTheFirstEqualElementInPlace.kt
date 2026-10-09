package conformance.mutablelistminusassign.amutablelistminusassignremovesthefirstequalelementinplace

// `-=` on a mutable list removes, in place, the FIRST element equal to the operand - a data class by its own equality,
// a value by its value - or every element a collection operand holds; a second name for the same list sees the change,
// and a missing element removes nothing.
data class P(val x: Int)

fun probe(): String {
    val ps = mutableListOf(P(1), P(2), P(1), P(3))
    val alias = ps
    ps -= P(1)
    ps -= P(9)
    val xs = mutableListOf(1, 2, 3, 2)
    xs -= 2
    xs -= listOf(3, 7)
    val words = mutableListOf("a", "b", "a")
    words -= "a"
    words -= setOf("b")
    val nested = mutableListOf(listOf(1), listOf(2), listOf(1))
    nested -= listOf(listOf(1))
    return listOf(ps, alias, xs, words, nested, alias === ps).joinToString("|")
}
