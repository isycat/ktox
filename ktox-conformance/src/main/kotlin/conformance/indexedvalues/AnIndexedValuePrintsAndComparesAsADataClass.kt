package conformance.indexedvalues.anindexedvalueprintsandcomparesasadataclass

// What withIndex answers is a data class: printed with its index and value, and equal to another with the same two.
fun probe(): String {
    val indexed = listOf("a", "b").withIndex().toList()
    val again = listOf("a", "c").withIndex().toList()
    return listOf(
        indexed.toString(),
        indexed.first().toString(),
        (indexed[0] == again[0]).toString(),
        (indexed[1] == again[1]).toString(),
        indexed.map { "${it.index}${it.value}" }.toString(),
    ).joinToString("\n")
}
