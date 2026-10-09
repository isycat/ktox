package conformance.listminusassign.alistvariableminusassignrebindsitwithoutthefirstequalelement

// `-=` on a read-only list variable rebinds it to the list without the FIRST element equal to the operand - a data
// class by its own equality - or without every element a collection operand holds; the list bound before is unchanged.
// A set variable loses the element; a map variable loses the key.
data class P(val x: Int)

class Holder {
    var items: List<P> = listOf(P(1), P(2), P(1))
}

fun probe(): String {
    var xs = listOf(1, 2, 3, 2)
    val before = xs
    xs -= 2
    xs -= listOf(3, 7)
    xs -= 9
    var ps = listOf(P(1), P(2), P(1))
    ps -= P(1)
    val holder = Holder()
    holder.items -= P(2)
    var set = setOf("a", "b", "c")
    set -= "b"
    set -= listOf("c", "z")
    var map = mapOf("a" to 1, "b" to 2, "c" to 3)
    map -= "a"
    map -= listOf("c")
    return listOf(xs, before, ps, holder.items, set, map).joinToString("|")
}
