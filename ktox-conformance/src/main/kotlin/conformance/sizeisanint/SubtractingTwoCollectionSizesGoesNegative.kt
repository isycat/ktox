package conformance.sizeisanint.subtractingtwocollectionsizesgoesnegative

fun probe(): String {
    val few = listOf(1)
    val many = listOf(1, 2, 3)
    return "" + (few.size - many.size) + "," + (few.count() - many.count()) + "," +
        (mapOf(1 to "a").size - many.size)
}
