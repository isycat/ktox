package conformance.elementequality.nestedcollectionelementsarefoundbycontent

// A collection's equality is its contents, so a list of lists finds a list equal to one it holds, and a list of sets a
// set with the same elements in any order.
fun probe(): String {
    val rows = listOf(listOf(1, 2), listOf(3), listOf(1, 2))
    val groups = listOf(setOf("a", "b"), setOf("c"))
    return "" + rows.indexOf(listOf(1, 2)) + "|" + rows.lastIndexOf(listOf(1, 2)) + "|" + rows.indexOf(listOf(9)) + "|" +
        groups.indexOf(setOf("b", "a")) + "|" + (listOf(3) in rows) + "|" + groups.contains(setOf("c"))
}
