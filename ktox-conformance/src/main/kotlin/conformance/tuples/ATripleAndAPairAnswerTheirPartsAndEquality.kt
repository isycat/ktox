package conformance.tuples.atripleandapairanswertheirpartsandequality

// A Triple answers its three parts by name and prints as `(a, b, c)`; a Pair, a Triple and an IndexedValue (what
// `withIndex` hands out) are data classes: equal by their parts, held as Any too, with one hash code for equal values,
// so a set of them holds each value once and a map keyed by one answers to an equal key.
fun probe(): String {
    val t = Triple(1, "b", 'c')
    val u = Triple(1, "b", 'c')
    val p = Pair(2, "x")
    val q = Pair(2, "x")
    val indexed = listOf("a", "b").withIndex().toList()
    val again = listOf("a", "b").withIndex().toList()
    val held: Any = p
    val alsoHeld: Any = Pair(2, "x")
    return listOf(
        t.first,
        t.second,
        t.third,
        t.toString(),
        t.equals(u),
        t == u,
        t.hashCode() == u.hashCode(),
        t == Triple(1, "b", 'd'),
        p.equals(q),
        p.equals(Pair(2, "y")),
        p.hashCode() == q.hashCode(),
        indexed[1].equals(again[1]),
        indexed[1] == IndexedValue(1, "b"),
        indexed[0] == IndexedValue(1, "a"),
        indexed[0].hashCode() == again[0].hashCode(),
        (indexed + again).toSet().size,
        indexed.toString(),
        held == alsoHeld,
        held == (Triple(0, "", 'x') as Any),
        mapOf(p to "pair", t to "triple")[q],
        mapOf(p to "pair", t to "triple")[u],
        "$t and $p",
    ).toString()
}
