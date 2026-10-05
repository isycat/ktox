package conformance.pairequality.apairsequalsasksitsparts

// A Pair's and a Triple's equals, called by name, asks their parts - of another Pair, of one held as an Any, of a
// value that is no Pair - and equal ones hash alike.
fun probe(): String {
    val a = Pair(1, "a")
    val b = 1 to "a"
    val c = Pair(1, "b")
    val t = Triple(1, 2, 3)
    val anyPair: Any = a
    return listOf(
        a.equals(b),
        a.equals(c),
        t.equals(Triple(1, 2, 3)),
        t.equals(Triple(1, 2, 4)),
        anyPair.equals(b),
        a.equals("x"),
        a.hashCode() == b.hashCode(),
        t.hashCode() == Triple(1, 2, 3).hashCode(),
    ).toString()
}
