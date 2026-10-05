package conformance.indexedvalues.anindexedvalueismadecomparedandtakenapart

// Kotlin's IndexedValue, made by its constructor as withIndex makes it: read by name, taken apart, compared by what it
// holds, printed as the data class it is, held in a set as one value.
fun probe(): String {
    val made = IndexedValue(2, "c")
    val named = IndexedValue(value = "v", index = 0)
    val fromList = listOf("a", "b", "c").withIndex().last()
    val (i, v) = made
    return listOf(
        made,
        named,
        made.index + i,
        made.value + v,
        made == fromList,
        made == IndexedValue(2, "d"),
        setOf(made, fromList, named).size,
    ).joinToString("|")
}
