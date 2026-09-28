package conformance.collectionliteraltype.alistofonelisthasoneelement

fun probe(): String {
    val rows = listOf(listOf(1, 2))
    val sets = setOf(setOf(1))
    val maps = listOf(mapOf("a" to 1))
    return "" + rows.size + "|" + sets.size + "|" + maps.size
}
