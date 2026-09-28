package conformance.elementequality.nestedcollectionelementscomparebycontent

fun probe(): String {
    val lists = listOf(listOf(1)).contains(listOf(1))
    val sets = listOf(setOf(1, 2)).contains(setOf(2, 1))
    return "$lists/$sets"
}
