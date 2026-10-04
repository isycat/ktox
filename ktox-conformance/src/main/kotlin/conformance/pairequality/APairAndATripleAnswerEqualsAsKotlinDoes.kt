package conformance.pairequality.apairandatripleanswerequalsaskotlindoes

// A Pair's and a Triple's equals, called by name or through `==`, compare their components; one held as Any, a null
// and another type are compared as Kotlin compares them, and an equal one hashes alike and is found in a collection.
fun probe(): String {
    val p = 1 to "a"
    val held: Any = 1 to "a"
    val t = Triple(1, 'b', 2.5)
    val other: Any? = null
    return listOf(
        p.equals(held),
        p.equals(2 to "a"),
        p.equals(other),
        p.equals("x"),
        held.equals(p),
        t.equals(Triple(1, 'b', 2.5)),
        t.equals(Triple(1, 'b', 3.5)),
        p == held,
        t == Triple(1, 'b', 2.5),
        t.hashCode() == Triple(1, 'b', 2.5).hashCode(),
        listOf(p, 2 to "b").contains(1 to "a"),
        setOf(t, Triple(1, 'b', 2.5)).size,
        mapOf(p to "first")[1 to "a"],
    ).joinToString("|")
}
